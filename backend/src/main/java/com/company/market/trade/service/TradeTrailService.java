package com.company.market.trade.service;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import com.company.market.common.exception.ApiException;
import com.company.market.common.exception.ErrorCode;
import com.company.market.common.exception.ValidationException;
import com.company.market.listing.service.ListingService;
import com.company.market.trade.domain.TradeHistory;
import com.company.market.trade.domain.TradeStats;
import com.company.market.trade.dto.CanceledTradePageResponse;
import com.company.market.trade.dto.CanceledTradeResponse;
import com.company.market.trade.dto.TradeTrailLineResponse;
import com.company.market.trade.repository.TradeHistoryRepository;
import com.company.market.trade.repository.TradeInfoRepository;
import com.company.market.user.service.UserDirectory;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 거래이력을 읽어 보여 주는 곳: 한 거래의 진행 내역, 취소된 거래 목록 (계획 2026-12-03-trade-trail-view.md). 쓰기는 TradeHistoryRecorder */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TradeTrailService {

	private static final int PAGE_SIZE = 20;

	/** 너무 큰 page 는 건너뛸 줄 수가 int 를 넘어 500 이 된다 */
	private static final int MAX_PAGE = 100_000;

	private final TradeHistoryRepository histories;

	private final TradeInfoRepository trades;

	private final ListingService listings;

	private final UserDirectory userDirectory;

	/** 그 거래의 구매자·판매자만. 남의 거래와 없는 거래는 같은 404 — 거래ID 가 있는지 알 수 없게 */
	public List<TradeTrailLineResponse> trail(String me, String tradeId) {
		List<TradeHistory> lines = histories.findTrail(tradeId, me);
		// 이력이 쌓이기 전(2026-12-02)부터 있던 내 거래는 404 가 아니라 빈 목록
		if (lines.isEmpty() && trades.findByTradeId(tradeId).filter(t -> me.equals(t.getUserId()) || me.equals(t.getSellerId())).isEmpty()) {
			throw new ApiException(ErrorCode.TRADE_NOT_FOUND);
		}
		return lines.stream().map(TradeTrailService::toLine).toList();
	}

	public CanceledTradePageResponse canceled(String me, int page) {
		if (page < 1 || page > MAX_PAGE) {
			throw new ValidationException(Map.of("page", "page 는 1 이상 " + MAX_PAGE + " 이하여야 합니다."));
		}
		Page<TradeHistory> rows = histories.findByStatsOfParty(me, TradeHistoryRecorder.CANCELED, PageRequest.of(page - 1, PAGE_SIZE));
		Map<String, String> names = listings.productNames(rows.stream().map(TradeHistory::getProdId).collect(Collectors.toSet()));
		Map<String, String> nicknames = userDirectory.nicknamesOf(
				rows.stream().map(h -> me.equals(h.getUserId()) ? h.getSellerId() : h.getUserId()).collect(Collectors.toSet()));
		List<CanceledTradeResponse> items = rows.stream().map(h -> {
			boolean asBuyer = me.equals(h.getUserId());
			return new CanceledTradeResponse(h.getTradeId(), h.getTradeDate(), asBuyer ? "buy" : "sell", names.get(h.getProdId()),
					nicknames.get(asBuyer ? h.getSellerId() : h.getUserId()), h.getTradeUnitPrice(), h.getTradeQuantity());
		}).toList();
		return new CanceledTradePageResponse(items, page, Math.max(1, rows.getTotalPages()), rows.getTotalElements());
	}

	/**
	 * 한 일과 한 사람은 거래상태와 조정회수로 정한다 — 이력에 한 사람 칸이 없다. 협상은 판매자(짝수 횟수)와 구매자(홀수)가 번갈아 답하고,
	 * 조정 줄의 횟수는 조정한 뒤 값이라 차례가 반대로 읽힌다. 거래상태가 빈 옛 줄은 구매확정(2026-12-02)
	 */
	private static TradeTrailLineResponse toLine(TradeHistory h) {
		int count = h.getAdjustCount() == null ? 0 : h.getAdjustCount();
		String stats = h.getTradeStats() == null ? TradeStats.CONFIRMED.label() : h.getTradeStats();
		String action;
		String actor;
		if (stats.equals(TradeHistoryRecorder.SOLD_OUT_CLOSED)) {
			action = "soldOut";
			actor = null;
		}
		else if (stats.equals(TradeHistoryRecorder.CANCELED)) {
			action = "cancel";
			actor = null;
		}
		else if (stats.equals(TradeStats.QUOTE_REQUESTED.label())) {
			action = count == 0 ? "quoteRequest" : "adjust";
			actor = count % 2 == 1 ? "seller" : "buyer";
		}
		else if (stats.equals(TradeStats.QUOTE_ACCEPTED.label()) || stats.equals(TradeStats.QUOTE_REJECTED.label())) {
			action = stats.equals(TradeStats.QUOTE_ACCEPTED.label()) ? "accept" : "reject";
			actor = count % 2 == 0 ? "seller" : "buyer";
		}
		else {
			action = stats.equals(TradeStats.REQUESTED.label()) ? "purchaseRequest" : "complete";
			actor = "buyer";
		}
		return new TradeTrailLineResponse(h.getTradeDate(), action, actor, h.getTradeUnitPrice(), h.getTradeQuantity(), h.getReqDeliDate());
	}

}
