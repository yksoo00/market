package com.company.market.trade.dto;

/**
 * 이 매물에 대한 내 진행 중 견적 (대기·수락). 직접 구매 전에 "견적이 있는데 새로 사나"를 확인하려고 쓴다 (2026-12-03).
 * tradeStats = quoteRequested | quoteAccepted
 */
public record MyQuoteResponse(String tradeId, String tradeStats, int orderUnitPrice, int orderQuantity) {
}
