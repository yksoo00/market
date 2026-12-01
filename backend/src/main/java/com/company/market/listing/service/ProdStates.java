package com.company.market.listing.service;

import java.util.List;

/**
 * 상품상태 3종과 좋은 순서 (미개봉이 가장 좋다, 2026-11-30). 대량구매의 "최소 상태" 비교가 쓴다 — 프론트 PROD_STATES·서버 PROD_STATE_PATTERN 과 같은 문구.
 * 레거시 매물에는 이 목록 밖의 자유 글이 있을 수 있어 그런 값은 순서를 알 수 없다(-1)
 */
public final class ProdStates {

	public static final String SEALED = "미개봉";

	public static final String OPENED = "단순 개봉";

	/** 사용기간을 받는 유일한 상태 */
	public static final String USED = "중고";

	/** 좋은 것부터 */
	public static final List<String> LABELS = List.of(SEALED, OPENED, USED);

	private ProdStates() {
	}

	/** 0 = 미개봉(가장 좋음), 1 = 단순 개봉, 2 = 중고. 목록 밖이거나 null 이면 -1 */
	public static int rank(String state) {
		return state == null ? -1 : LABELS.indexOf(state.trim());
	}

}
