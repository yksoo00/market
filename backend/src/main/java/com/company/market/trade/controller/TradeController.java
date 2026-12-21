package com.company.market.trade.controller;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import com.company.market.common.api.ApiResponse;
import com.company.market.common.auth.AuthenticatedUser;
import com.company.market.common.idempotency.IdempotencyGuard;
import com.company.market.listing.dto.ListingPageResponse;
import com.company.market.listing.dto.ListingSearchCondition;
import com.company.market.trade.dto.MyQuoteResponse;
import com.company.market.trade.dto.TradeTrailLineResponse;
import com.company.market.trade.dto.CanceledTradePageResponse;
import com.company.market.trade.dto.QuoteAdjustRequest;
import com.company.market.trade.dto.QuoteCreateRequest;
import com.company.market.trade.dto.QuoteReplyRequest;
import com.company.market.trade.dto.QuoteReplyTurnRequest;
import com.company.market.trade.dto.TradeCancelRequest;
import com.company.market.trade.dto.QuoteReplyResponse;
import com.company.market.trade.dto.QuoteRequestListResponse;
import com.company.market.trade.dto.QuotePurchaseRequest;
import com.company.market.trade.dto.TradeCreateRequest;
import com.company.market.trade.dto.TradeFilter;
import com.company.market.trade.dto.TradeHistoryPageResponse;
import com.company.market.trade.dto.TradePageResponse;
import com.company.market.trade.dto.TradeResponse;
import com.company.market.trade.dto.TradeScopesResponse;
import com.company.market.trade.service.TradeTrailService;
import com.company.market.trade.service.QuoteBulkService;
import com.company.market.trade.service.TradeActivityService;
import com.company.market.trade.service.TradeService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/trades")
@RequiredArgsConstructor
public class TradeController {

	private final TradeService trades;

	private final TradeActivityService activity;

	private final QuoteBulkService quoteBulk;

	private final IdempotencyGuard idempotency;

	private final TradeTrailService trailService;

	/** 구매요청. 응답 유실 후 재전송은 멱등 키로 처음 거래를 돌려준다. TODO(rate limit 보류, decisions.md 2026-10-19): 요청 한도를 지웠다 */
	@PostMapping
	public ResponseEntity<ApiResponse<TradeResponse>> create(@AuthenticationPrincipal AuthenticatedUser me,
			@Valid @RequestBody TradeCreateRequest req,
			@RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey) {
		TradeResponse created = idempotency.run("trade-create", me.id(), idempotencyKey,
				() -> trades.request(me.id(), req),
				TradeResponse::tradeId, tradeId -> trades.get(me.id(), tradeId));
		return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(created));
	}

	/** 견적 요청 N건. 재전송은 멱등 키로 처음 결과(거래ID 목록)를 돌려준다 */
	@PostMapping("/quotes")
	public ResponseEntity<ApiResponse<List<TradeResponse>>> quotes(@AuthenticationPrincipal AuthenticatedUser me,
			@Valid @RequestBody QuoteCreateRequest req,
			@RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey) {
		List<TradeResponse> created = idempotency.run("quote-create", me.id(), idempotencyKey,
				() -> trades.requestQuotes(me.id(), req),
				list -> list.stream().map(TradeResponse::tradeId).collect(Collectors.joining(",")),
				// 응답이 유실된 뒤 그중 하나를 취소했으면(행 삭제) 그 줄만 빠진다 — 전체를 404 로 만들지 않는다
				ids -> Arrays.stream(ids.split(",")).flatMap(id -> trades.find(me.id(), id).stream()).toList());
		return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(created));
	}

	/** 수락된 견적에서 구매자 [구매] — 같은 거래가 구매요청이 된다 (새 거래 없음) */
	@PostMapping("/{tradeId}/purchase")
	public ApiResponse<TradeResponse> purchaseFromQuote(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable String tradeId,
			@Valid @RequestBody QuotePurchaseRequest req) {
		return ApiResponse.of(trades.purchaseFromQuote(me.id(), tradeId, req));
	}

	/** 구매자 거래완료 → 구매확정 */
	@PostMapping("/{tradeId}/complete")
	public ApiResponse<TradeResponse> complete(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable String tradeId) {
		return ApiResponse.of(trades.complete(me.id(), tradeId));
	}

	/** 내가 받은 견적요청 전부(오래된 순 30건) — 한꺼번에 처리 모달 */
	@GetMapping("/quote-requests")
	public ApiResponse<QuoteRequestListResponse> quoteRequests(@AuthenticationPrincipal AuthenticatedUser me) {
		return ApiResponse.of(quoteBulk.list(me.id()));
	}

	/** 받은 견적요청 한꺼번에 수락·거절 — 건별 결과. 같은 매물 묶음은 합계가 재고를 넘으면 통째로 실패 */
	@PostMapping("/quote-requests/reply")
	public ApiResponse<QuoteReplyResponse> replyQuoteRequests(@AuthenticationPrincipal AuthenticatedUser me, @Valid @RequestBody QuoteReplyRequest req) {
		return ApiResponse.of(quoteBulk.reply(me.id(), req.tradeIds(), req.accept()));
	}

	/** 차례인 사람의 견적 수락 → 견적수락 */
	@PostMapping("/{tradeId}/accept")
	public ApiResponse<TradeResponse> accept(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable String tradeId,
			@Valid @RequestBody QuoteReplyTurnRequest req) {
		return ApiResponse.of(trades.accept(me.id(), tradeId, req));
	}

	/** 차례인 사람의 견적 거절 → 견적거절 */
	@PostMapping("/{tradeId}/reject")
	public ApiResponse<TradeResponse> reject(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable String tradeId,
			@Valid @RequestBody QuoteReplyTurnRequest req) {
		return ApiResponse.of(trades.reject(me.id(), tradeId, req));
	}

	/** 차례인 사람의 견적 조정 (합쳐서 3번) */
	@PostMapping("/{tradeId}/adjust")
	public ApiResponse<TradeResponse> adjust(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable String tradeId,
			@Valid @RequestBody QuoteAdjustRequest req) {
		return ApiResponse.of(trades.adjust(me.id(), tradeId, req));
	}

	/** 확정 전 취소 (구매자·판매자). 행이 지워지므로 돌려줄 거래가 없다 → 204 */
	@PostMapping("/{tradeId}/cancel")
	public ResponseEntity<Void> cancel(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable String tradeId,
			@RequestBody(required = false) TradeCancelRequest seen) {
		trades.cancel(me.id(), tradeId, seen == null ? TradeCancelRequest.UNSEEN : seen);
		return ResponseEntity.noContent().build();
	}

	/** 내 구매(role=buyer)·받은 구매요청(role=seller, reg 로 한 매물). active=true 면 진행 중 상태만. status·q·from·to·minAmount·maxAmount·sort 는 선택 필터. 본인 id 는 인증 정보에서만. 읽기라 한도 없음 */
	@GetMapping
	public ApiResponse<TradePageResponse> list(@AuthenticationPrincipal AuthenticatedUser me,
			@RequestParam(required = false) String role, @RequestParam(required = false) String reg,
			@RequestParam(required = false) String cursor, @RequestParam(defaultValue = "false") boolean active,
			@RequestParam(required = false) Integer page, @RequestParam(required = false) String status,
			@RequestParam(required = false) String q, @RequestParam(required = false) String field,
			@RequestParam(required = false) String from, @RequestParam(required = false) String to,
			@RequestParam(required = false) Long minAmount, @RequestParam(required = false) Long maxAmount,
			@RequestParam(required = false) String sort) {
		return ApiResponse.of(trades.list(me.id(), role, reg, cursor, active, page, status,
				new TradeFilter(q, field, from, to, minAmount, maxAmount, sort)));
	}

	/**
	 * 내 거래이력(구매확정만). side = all(기본) | buy | sell. q·field(all|name|brand)·from·to·minAmount·maxAmount·sort 는 선택 필터.
	 * 본인 id 는 인증 정보에서만
	 */
	@GetMapping("/history")
	public ApiResponse<TradeHistoryPageResponse> history(@AuthenticationPrincipal AuthenticatedUser me,
			@RequestParam(required = false) String side, @RequestParam(required = false) String cursor,
			@RequestParam(required = false) Integer page, @RequestParam(required = false) String q,
			@RequestParam(required = false) String field, @RequestParam(required = false) String from,
			@RequestParam(required = false) String to, @RequestParam(required = false) Long minAmount,
			@RequestParam(required = false) Long maxAmount, @RequestParam(required = false) String sort) {
		return ApiResponse.of(activity.history(me.id(), side, cursor, page,
				new TradeFilter(q, field, from, to, minAmount, maxAmount, sort)));
	}

	/** 한 거래의 진행 내역(오래된 순) — 그 거래의 구매자·판매자만 */
	@GetMapping("/{tradeId}/trail")
	public ApiResponse<List<TradeTrailLineResponse>> trail(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable String tradeId) {
		return ApiResponse.of(trailService.trail(me.id(), tradeId));
	}

	/** 내가 구매자·판매자였던 취소 거래, 최신순 20건 */
	@GetMapping("/canceled")
	public ApiResponse<CanceledTradePageResponse> canceled(@AuthenticationPrincipal AuthenticatedUser me,
			@RequestParam(defaultValue = "1") int page) {
		return ApiResponse.of(trailService.canceled(me.id(), page));
	}

	/** 검색 범위 탭 판정 { sales, purchases } */
	@GetMapping("/scopes")
	public ApiResponse<TradeScopesResponse> scopes(@AuthenticationPrincipal AuthenticatedUser me) {
		return ApiResponse.of(activity.scopes(me.id()));
	}

	/** 내가 거래한 매물 검색(검색 "내 구매" 범위). 조건·응답은 GET /api/v1/listings 와 같다 */
	@GetMapping("/listings")
	public ApiResponse<ListingPageResponse> purchasedListings(@AuthenticationPrincipal AuthenticatedUser me,
			@Valid @ModelAttribute ListingSearchCondition condition) {
		return ApiResponse.of(activity.purchasedListings(me.id(), condition));
	}

	/** 내 매물별 구매요청 건수 { regDate: n } — 내 판매글 표. 매물 검색 응답에 넣지 않는 이유: 매물 → 거래 역참조(순환 의존) */
	@GetMapping("/pending-counts")
	public ApiResponse<Map<String, Long>> pendingCounts(@AuthenticationPrincipal AuthenticatedUser me) {
		return ApiResponse.of(trades.pendingCounts(me.id()));
	}

	/** 내 매물별로 묶인 수량 { regDate: n } — 장바구니·수락된 견적·구매요청이 잡아 둔 합계. pending-counts 와 같은 이유로 매물 응답에 넣지 않는다 */
	@GetMapping("/held-quantities")
	public ApiResponse<Map<String, Long>> heldQuantities(@AuthenticationPrincipal AuthenticatedUser me) {
		return ApiResponse.of(trades.heldQuantities(me.id()));
	}

	/** 이 매물에 대한 내 대기·수락 견적 (없으면 data 없음) — 직접 구매 전 확인용. 판매자 키는 공개용 uid */
	@GetMapping("/my-quote")
	public ApiResponse<MyQuoteResponse> myQuote(@AuthenticationPrincipal AuthenticatedUser me, @RequestParam String sellerId,
			@RequestParam String regDate) {
		return ApiResponse.of(trades.myQuote(me.id(), sellerId, regDate));
	}

}
