package com.company.market.trade.service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.company.market.common.exception.ApiException;
import com.company.market.common.exception.ErrorCode;
import com.company.market.listing.service.ListingDeletingEvent;
import com.company.market.listing.service.ListingProductChangedEvent;
import com.company.market.listing.service.ListingTermsChangingEvent;
import com.company.market.trade.domain.TradeStats;
import com.company.market.trade.domain.TradeType;
import com.company.market.trade.repository.CartInfoRepository;
import com.company.market.trade.repository.TradeInfoRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 매물 쪽 변경에 거래 행을 맞춘다. 같은 트랜잭션에서 동기로 들린다.
 * - 매물 삭제: 그 매물의 견적(요청·거절)·장바구니 행을 같이 지운다 (사용자 결정 2026-10-21 — 누구나 보낼 수 있는 행이라 판매자 삭제를
 *   막으면 안 된다). 수락된 견적·구매요청·거래 행이 남아 있으면 LISTING_HAS_TRADES 로 삭제를 막는다 — FK 가 없어(2026-10-27) DB 대신 여기서.
 * - 매물 상품 변경: 거래 행의 prod_id 를 새 값으로 (거래는 매물 PK 세 값으로 매물을 찾는다).
 */
@Component
@RequiredArgsConstructor
class TradeListingCleanup {

	private final TradeInfoRepository trades;

	private final CartInfoRepository cartInfos;

	private final TradeHistoryRecorder historyRecorder;

	@EventListener
	void onListingDeleting(ListingDeletingEvent event) {
		// 수락된 견적은 구매자 몫으로 수량이 묶여 있다 — 조용히 지우지 않고 남겨 아래 검사가 삭제를 막는다 (2026-11-02)
		// 지워지는 견적도 구매자가 취소한 것과 같게 이력에 취소를 남긴다 (계획 2026-12-02). 장바구니·비교는 이력에 안 쌓는 행이다
		List<TradeStats> removedQuoteStats = List.of(TradeStats.QUOTE_REQUESTED, TradeStats.QUOTE_REJECTED);
		trades.findByListingAndTypeAndStats(event.sellerId(), event.regDate(), event.prodId(), TradeType.QUOTE, removedQuoteStats)
			.forEach(historyRecorder::recordCanceled);
		trades.deleteByListingAndTypeAndStats(event.sellerId(), event.regDate(), event.prodId(), TradeType.QUOTE, removedQuoteStats);
		trades.deleteByListingAndTypeAndStats(event.sellerId(), event.regDate(), event.prodId(), TradeType.REVIEW,
				List.of(TradeStats.CART, TradeStats.COMPARE));
		cartInfos.deleteByListing(event.sellerId(), event.regDate(), event.prodId());
		if (trades.existsBySellerIdAndProdRegDateAndProdId(event.sellerId(), event.regDate(), event.prodId())) {
			throw new ApiException(ErrorCode.LISTING_HAS_TRADES);
		}
	}

	/**
	 * 구매요청·수락된 견적·구매확정이 있는 매물은 상품을 바꿀 수 없다 — 바꾸면 그 거래 행의 상품도 따라 바뀌어 구매자가 산 것과 다른 상품이
	 * 보인다 (2026-12-02). 견적요청·견적거절·장바구니·비교만 있으면 바꿀 수 있다. 던지면 매물 수정이 통째로 롤백된다
	 */
	@EventListener
	void onListingProductChanged(ListingProductChangedEvent event) {
		if (trades.existsBySellerIdAndProdRegDateAndProdIdAndTradeStatsIn(event.sellerId(), event.regDate(), event.oldProdId(),
				List.of(TradeStats.REQUESTED, TradeStats.QUOTE_ACCEPTED, TradeStats.CONFIRMED))) {
			String message = ErrorCode.LISTING_PRODUCT_LOCKED.message();
			throw new ApiException(ErrorCode.LISTING_PRODUCT_LOCKED, message, Map.of("prodName", message, "prodBrand", message));
		}
		trades.changeListingProdId(event.sellerId(), event.regDate(), event.oldProdId(), event.newProdId());
		cartInfos.changeProdNo(event.sellerId(), event.regDate(), event.oldProdId(), event.newProdId());
	}

	/**
	 * 구매요청이나 수락된 견적이 있으면 상품 상태·제공가능일을 바꿀 수 없다 — 수락된 견적의 [구매]가 매물의 지금 값을 다시 복사하므로 구매자가
	 * 수락한 때와 다른 조건을 사게 된다 (2026-12-02). 대기 견적만 있으면 바꿀 수 있다
	 */
	@EventListener
	void onListingTermsChanging(ListingTermsChangingEvent event) {
		if (trades.existsBySellerIdAndProdRegDateAndProdIdAndTradeStatsIn(event.sellerId(), event.regDate(), event.prodId(),
				List.of(TradeStats.REQUESTED, TradeStats.QUOTE_ACCEPTED))) {
			String message = ErrorCode.LISTING_TERMS_LOCKED.message();
			Map<String, String> fields = new LinkedHashMap<>();
			if (event.prodStateChanged()) {
				fields.put("prodState", message);
			}
			if (event.deliveryDateChanged()) {
				fields.put("deliveryDate", message);
			}
			throw new ApiException(ErrorCode.LISTING_TERMS_LOCKED, message, fields);
		}
	}

}
