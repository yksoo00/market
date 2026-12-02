package com.company.market.trade.dto;

import com.company.market.common.time.KoreanDates;
import com.company.market.listing.dto.ListingCreateRequest;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/** 견적 조정. 수량·요청사항은 첫 요청 값 그대로라 받지 않는다. 단가 상한(거래의 등록단가)은 서비스가 본다 */
public record QuoteAdjustRequest(
		@NotNull @Min(value = 1, message = "단가는 1원 이상이어야 합니다.") Integer orderUnitPrice,
		@NotBlank(message = TradeCreateRequest.REQ_DELI_DATE_REQUIRED)
		@Pattern(regexp = ListingCreateRequest.DELIVERY_DATE_PATTERN, message = TradeCreateRequest.REQ_DELI_DATE_MESSAGE) String reqDeliDate,
		@NotNull @Min(0) Integer adjustCount) {

	public QuoteAdjustRequest {
		reqDeliDate = KoreanDates.normalizeDateOrKeep(reqDeliDate);
	}
}
