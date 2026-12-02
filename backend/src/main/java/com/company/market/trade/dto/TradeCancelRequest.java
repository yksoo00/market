package com.company.market.trade.dto;

/**
 * 취소 때 화면에서 본 상태(코드)와 조정 횟수 — 선택. 보냈는데 지금과 다르면 409. 견적은 상태마다 취소의 뜻이 달라,
 * 협상 중이라고 본 화면의 취소가 그사이 수락된 거래를 지우면 안 된다.
 */
public record TradeCancelRequest(String tradeStats, Integer adjustCount) {

	public static final TradeCancelRequest UNSEEN = new TradeCancelRequest(null, null);

}
