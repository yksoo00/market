package com.company.market.trade.dto;

/** 취소됨 목록 한 줄. side = 내가 구매자(buy)냐 판매자(sell)냐, canceledAt 은 yyyyMMddHHmmss */
public record CanceledTradeResponse(String tradeId, String canceledAt, String side, String prodName, String counterpartNickname,
		Integer unitPrice, Integer quantity) {
}
