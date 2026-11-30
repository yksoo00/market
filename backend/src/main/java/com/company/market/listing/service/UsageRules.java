package com.company.market.listing.service;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Map;

/** 제조년월·사용기간 규칙 (security.md "매물"). 등록·수정·다량 등록이 같이 써서 문구와 경계가 어긋나지 않게 */
final class UsageRules {

	static final String USE_PERIOD_REQUIRED = "중고는 사용기간을 입력해 주세요.";

	static final String USE_PERIOD_NOT_USED = "사용기간은 중고일 때만 입력합니다.";

	static final String MFG_YM_MESSAGE = "제조년월은 이번 달까지의 연월이어야 합니다.";

	private static final YearMonth EARLIEST = YearMonth.of(1980, 1);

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

	/** yyyyMM. null·빈 값은 입력 안 함. today 는 한국 날짜 */
	static void checkMfgYm(String mfgYm, LocalDate today, Map<String, String> failures) {
		if (mfgYm == null || mfgYm.isEmpty()) {
			return;
		}
		if (!mfgYm.matches("\\d{6}")) {
			failures.putIfAbsent("mfgYm", MFG_YM_MESSAGE);
			return;
		}
		try {
			YearMonth value = YearMonth.of(Integer.parseInt(mfgYm.substring(0, 4)), Integer.parseInt(mfgYm.substring(4)));
			if (value.isBefore(EARLIEST) || value.isAfter(YearMonth.from(today))) {
				failures.putIfAbsent("mfgYm", MFG_YM_MESSAGE);
			}
		}
		catch (DateTimeException e) {
			failures.putIfAbsent("mfgYm", MFG_YM_MESSAGE);
		}
	}

}
