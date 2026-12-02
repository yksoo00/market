package com.company.market.listing.service;

/**
 * 매물 수정에서 상품 상태나 제공가능일이 실제로 바뀌기 직전. 같은 트랜잭션 안에서 동기로 들린다 — 거래 도메인이 그 매물에
 * 구매요청·수락된 견적이 있으면 예외로 막을 수 있게 (수락된 견적의 [구매]가 매물의 지금 값을 다시 복사하므로, 2026-12-02)
 */
public record ListingTermsChangingEvent(String sellerId, String regDate, String prodId, boolean prodStateChanged,
		boolean deliveryDateChanged) {
}
