package com.company.market.trade.service;


/**
 * 견적·거래 단계 하나 = 메일 이벤트 하나. 커밋 뒤 TradeMailListener 가 받는 사람을 골라 보낸다.
 * actorId 는 그 동작을 한 사람(거래 취소처럼 받는 사람이 누가 했느냐로 갈릴 때).
 */
public record TradeMailEvent(Kind kind, String tradeId, String buyerId, String sellerId, String actorId, String prodName,
		Integer salesUnitPrice, int unitPrice, int quantity, String reqDeliDate, int adjustCount,
		/** 조정 전 값 — 견적 조정에서만, 나머지는 null */
		Integer prevUnitPrice, String prevReqDeliDate) {

	public enum Kind {
		/** → 판매자 */
		QUOTE_REQUESTED,
		/** → 조정하지 않은 쪽 */
		QUOTE_ADJUSTED,
		/** → 수락하지 않은 쪽 */
		QUOTE_ACCEPTED,
		/** → 거절하지 않은 쪽 */
		QUOTE_REJECTED,
		/** → 판매자 */
		QUOTE_CANCELED,
		/** → 판매자 */
		PURCHASE_REQUESTED,
		/** → 취소하지 않은 쪽 */
		PURCHASE_CANCELED,
		/** → 둘 다 */
		PURCHASE_CONFIRMED,
		/** → 구매자. 판매완료로 대기 견적이 끝남 (판매자가 거절한 것과 문구를 가른다) */
		QUOTE_CLOSED_SOLD_OUT
	}

}
