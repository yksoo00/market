package com.company.market.trade.dto;

/**
 * 거래 진행 내역 한 줄 (계획 2026-12-03). action = quoteRequest|adjust|accept|reject|purchaseRequest|complete|cancel|soldOut,
 * actor = buyer|seller (취소와 판매완료 종료는 한 사람이 없어 null). at 은 yyyyMMddHHmmss, reqDeliDate 는 저장된 값 그대로(거래 응답과 같다).
 */
public record TradeTrailLineResponse(String at, String action, String actor, Integer unitPrice, Integer quantity, String reqDeliDate) {
}
