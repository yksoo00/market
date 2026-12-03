package com.company.market.trade.dto;

import java.util.List;

public record CanceledTradePageResponse(List<CanceledTradeResponse> items, int page, int totalPages, long total) {
}
