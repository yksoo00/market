package com.company.market.trade.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/** 견적 수락·거절. adjustCount = 화면에서 본 조정 횟수 — DB 와 다르면 못 본 금액이라 409 */
public record QuoteReplyTurnRequest(@NotNull @Min(0) Integer adjustCount) {
}
