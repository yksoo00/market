package com.company.market;

import java.util.concurrent.ThreadLocalRandom;

import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 테스트용 사용자 행 — 판매자 키가 공개용 uid 로 바뀐 뒤(2026-12-02) 응답·요청의 uid 를 로그인 아이디로 되돌리려면 사용자 행이 있어야 한다.
 * 가짜 로그인 아이디(TestUids)를 쓰는 서비스 테스트가 판매자를 실제 사용자로 만든다
 */
public final class TestUsers {

	private TestUsers() {
	}

	/** 로그인 아이디의 uid. 사용자가 없으면 행을 만들어 돌려준다 (이미 있으면 그대로) */
	public static String uid(JdbcTemplate jdbc, String loginId) {
		String uid = jdbc.query("select uid from trd_user_info where user_id = ?", rs -> rs.next() ? rs.getString(1) : null, loginId);
		if (uid != null) {
			return uid;
		}
		uid = "UT%09d".formatted(ThreadLocalRandom.current().nextLong(1_000_000_000L));
		jdbc.update("""
				insert into trd_user_info (uid, user_id, password, user_class, user_name, dt_reg, dt_update)
				values (?, ?, 'hashed', 'personal', '사용자', '20261202000000', '20261202000000')
				""", uid, loginId);
		return uid;
	}

}
