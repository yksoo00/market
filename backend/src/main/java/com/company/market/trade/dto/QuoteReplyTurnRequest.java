package com.company.market.trade.dto;

import com.company.market.common.time.KoreanDates;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 견적 수락·거절. 넷 다 화면에서 본 값이고 DB 와 하나라도 다르면 409. 횟수만으로는 모자란다 — 취소로 지운 거래ID 는 다시
 * 쓰일 수 있고, 새 협상은 횟수가 다시 0 이다.
 */
public record QuoteReplyTurnRequest(@NotNull @Min(0) Integer adjustCount, @NotNull @Min(1) Integer orderUnitPrice,
		@NotNull @Min(1) Integer orderQuantity, @NotBlank @Size(max = 10) String reqDeliDate) {

	public QuoteReplyTurnRequest {
		reqDeliDate = KoreanDates.normalizeDateOrKeep(reqDeliDate);
	}
}
