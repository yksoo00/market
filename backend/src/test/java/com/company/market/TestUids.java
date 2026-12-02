package com.company.market;

import java.util.concurrent.ThreadLocalRandom;

/** 테스트용 가짜 사용자 키 — 로그인 아이디 형식(소문자 ut + 숫자 9자리)이라 실제 가입 아이디와 겹치지 않고 옛 uid 형식(UP·UT + 숫자)도 아니다 (2026-12-02) */
public final class TestUids {

	private TestUids() {
	}

	public static String random() {
		return "ut%09d".formatted(ThreadLocalRandom.current().nextLong(1_000_000_000L));
	}

}
