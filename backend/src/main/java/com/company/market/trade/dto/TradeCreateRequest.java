package com.company.market.trade.dto;


import com.company.market.listing.dto.ListingCreateRequest;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 구매요청. 매물은 (sellerId, regDate). 거래 단가는 받지 않는다 — 등록단가로 고정 (사용자 결정 2026-10-15).
 * seenUnitPrice 는 구매 화면에서 본 단가 — 지금 매물 단가와 다르면 서버가 거절한다 (2026-12-02, 보는 사이 판매자가 올리거나
 * 일부러 옛 화면을 켜 두고 노리는 것을 막는다). 필수라서 이 칸을 빼고 API 를 불러 우회할 수 없다.
 * 납품희망일은 필수 (정의서 NOT NULL, 2026-10-27 — 화면 기본값은 제공가능일). 구매자 id 는 인증 정보에서만.
 */
public record TradeCreateRequest(
		@NotBlank @Size(max = 20) String sellerId,
		@NotBlank @Size(max = 14) String regDate,
		@NotNull @Min(1) @Max(100_000) Integer orderQuantity,
		@NotBlank(message = REQ_DELI_DATE_REQUIRED)
		@Pattern(regexp = ListingCreateRequest.DELIVERY_DATE_PATTERN, message = REQ_DELI_DATE_MESSAGE) String reqDeliDate,
		@Size(max = 100) String remarks,
		// 장바구니에서 누른 구매면 그 줄의 거래ID — 있으면 그 줄이 구매요청이 된다 (같은 매물이 여러 줄이라 매물로는 못 찾는다, 2026-11-02). 없으면 새 거래
		@Size(max = 20) String cartTradeId,
		@NotNull @Min(0) @Max(1_000_000_000) Integer seenUnitPrice) {

	public TradeCreateRequest {
		reqDeliDate = com.company.market.common.time.KoreanDates.normalizeDateOrKeep(reqDeliDate);
	}

	public TradeCreateRequest(String sellerId, String regDate, Integer orderQuantity, String reqDeliDate, String remarks,
			Integer seenUnitPrice) {
		this(sellerId, regDate, orderQuantity, reqDeliDate, remarks, null, seenUnitPrice);
	}

	public static final String REQ_DELI_DATE_MESSAGE = "납품희망일은 날짜 형식이어야 합니다 (2026-10-10 또는 20261010).";

	public static final String REQ_DELI_DATE_REQUIRED = "납품희망일을 입력해 주세요.";

}
