package com.company.market.listing.service;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Map;

/** 제조년월일·사용기간 규칙 (security.md "매물"). 등록·수정·다량 등록이 같이 써서 문구와 경계가 어긋나지 않게 */
final class UsageRules {

	static final String USE_PERIOD_REQUIRED = "중고는 사용기간을 입력해 주세요.";

	static final String USE_PERIOD_NOT_USED = "사용기간은 중고일 때만 입력합니다.";

	static final String MAKE_DATE_MESSAGE = "제조년월일은 오늘까지의 날짜여야 합니다.";

	private static final LocalDate EARLIEST = LocalDate.of(1980, 1, 1);

	private UsageRules() {
	}

	/** usePeriod 의 숫자 범위는 DTO(@Min/@Max)가 본다. 여기는 상태와의 관계 */
	static void checkUsePeriod(String prodState, Integer usePeriod, Map<String, String> failures) {
		if (ProdStates.USED.equals(prodState)) {
			if (usePeriod == null) {
				failures.putIfAbsent("usePeriod", USE_PERIOD_REQUIRED);
			}
		}
		else if (usePeriod != null) {
			failures.putIfAbsent("usePeriod", USE_PERIOD_NOT_USED);
		}
	}

	/** yyyyMMdd. null·빈 값은 입력 안 함. today 는 한국 날짜 */
	static void checkMakeDate(String makeDate, LocalDate today, Map<String, String> failures) {
		if (makeDate == null || makeDate.isEmpty()) {
			return;
		}
		if (!makeDate.matches("\\d{8}")) {
			failures.putIfAbsent("makeDate", MAKE_DATE_MESSAGE);
			return;
		}
		try {
			// BASIC_ISO_DATE 는 STRICT 라 없는 날짜(20230229)를 거절한다
			LocalDate value = LocalDate.parse(makeDate, DateTimeFormatter.BASIC_ISO_DATE);
			if (value.isBefore(EARLIEST) || value.isAfter(today)) {
				failures.putIfAbsent("makeDate", MAKE_DATE_MESSAGE);
			}
		}
		catch (DateTimeException e) {
			failures.putIfAbsent("makeDate", MAKE_DATE_MESSAGE);
		}
	}

}
