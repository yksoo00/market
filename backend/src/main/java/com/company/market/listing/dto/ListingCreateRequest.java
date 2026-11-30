package com.company.market.listing.dto;

import java.util.List;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 매물 등록. prodId 가 있으면 그 상품마스터를 쓰고 상품 칸(categoryCode~prodSpecInfo)은 무시한다.
 * prodId 가 없으면 상품 칸(categoryCode·prodName·prodBrand 필수)으로 마스터를 찾거나 새로 만든다 — 필수 검사는 서비스(조건부라 @NotBlank 로 못 한다).
 * 새 마스터의 prodId 는 서버가 채번한다 — 클라이언트의 prodId 는 이미 있는 마스터를 고르는 용도뿐 (security.md "매물").
 * 보증기한·불량지원방법·대체품·테스트리포트·정품인증서는 등록 시점에 받지 않는다. 등록 후 필요한 사람만
 * PATCH(ListingUpdateRequest)로 추가한다.
 * 경로 필드(photos·데이터시트)는 /api/v1/uploads 가 돌려준 키 — 본인이 올린 것만 받는다 (UploadService.claim).
 */
public record ListingCreateRequest(
		@Size(max = 20) String prodId,
		@Size(max = 12) String categoryCode,
		@Size(max = 50) String prodName,
		@Size(max = 20) String prodNo,
		@Size(max = 40) String prodBrand,
		@Size(max = 20) String prodClassNo,
		@Size(max = 100) String prodSpecInfo,
		// 보증년수 — 개월 수. 목록(ListingService.USEFUL_LIFE_MONTHS) 검사는 서비스 (보증기간 WARRANTY_DAYS 와 같은 방식)
		Integer prodUsefulLife,
		@Size(max = 20) String warrantyMethod,
		@Size(max = 40) String alterProdName,
		@Size(max = 100) String productDataSheet,
		@NotBlank @Size(max = 20) String tradeType,
		@NotBlank @Pattern(regexp = PROD_STATE_PATTERN, message = PROD_STATE_MESSAGE) String prodState,
		@NotNull @Min(0) @Max(1_000_000_000) Integer salesUnitPrice,
		@NotNull @Min(1) @Max(100_000) Integer salesQuantity,
		@Min(1) @Max(100_000) Integer minOrderQuantity,
		@Min(1) @Max(100_000) Integer orderUnit,
		@NotBlank(message = DELIVERY_DATE_REQUIRED)
		@Pattern(regexp = DELIVERY_DATE_PATTERN, message = DELIVERY_DATE_MESSAGE) String deliveryDate,
		@Size(max = 200) String description,
		@Size(max = 100) String listingDataSheet,
		// 대표 사진(첫 장) 필수 — 등록 화면의 규칙과 같다. 단 마스터를 골랐고 그 마스터에 사진이 있으면 비워도 된다(서비스가 검사).
		// 수정(ListingUpdateRequest)은 옛 매물도 열 수 있어 필수로 하지 않는다
		@Size(max = 4) List<@NotBlank @Size(max = 100) String> photos,
		// 제조년월 yyyyMM(선택)·사용기간 개월(중고만 필수). 상태와의 관계·연월 범위는 서비스(UsageRules)
		@Size(max = 6) String mfgYm,
		@Min(value = 0, message = USE_PERIOD_RANGE) @Max(value = 600, message = USE_PERIOD_RANGE) Integer usePeriod,
		// 보증·서류 (2026-11-30 추가등록을 등록에 합침). 보증일 규칙(0 또는 14~1080)은 서비스. 대체품은 새로 쓰는 값 40자(마스터 대체상품명 칸과 같다)
		Integer warrantyPeriod,
		@Size(max = 10) String warrantyCoverage,
		@Size(max = 40) String replaceProd,
		@Size(max = 100) String testReport,
		@Size(max = 100) String certificateOfAuthen) {

	public ListingCreateRequest {
		deliveryDate = com.company.market.common.time.KoreanDates.normalizeDateOrKeep(deliveryDate);
		mfgYm = mfgYm == null || mfgYm.isBlank() ? null : mfgYm.trim();
	}

	public static final String USE_PERIOD_RANGE = "사용기간은 0~600개월입니다.";

	/** 등록 폼 드롭다운 값만 (2026-11-30, security.md "매물"). 옛 값은 마이그레이션이 바꿨다 (V202611301200) */
	public static final String PROD_STATE_PATTERN = "^(미개봉|단순 개봉|중고)$";

	public static final String PROD_STATE_MESSAGE = "상품상태는 목록에서 고른 값이어야 합니다 (미개봉, 단순 개봉, 중고).";

	/** 형식만 본다 — 입력이 올바른 날짜면 생성자가 먼저 yyyyMMdd 로 바꾸므로 여기서는 8자리 숫자만 통과한다. 빈 값은 각 요청이 따로 막는다 (제공가능일은 정의서 NOT NULL 이라 등록·수정 모두 필수, 2026-10-27) */
	public static final String DELIVERY_DATE_PATTERN = "^(\\d{8})?$";

	public static final String DELIVERY_DATE_MESSAGE = "제공가능일은 날짜 형식이어야 합니다 (2026-10-10 또는 20261010).";

	public static final String DELIVERY_DATE_REQUIRED = "제공가능일을 입력해 주세요.";

}
