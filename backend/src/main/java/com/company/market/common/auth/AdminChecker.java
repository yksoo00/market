package com.company.market.common.auth;

import com.company.market.common.config.AppProperties;
import com.company.market.user.service.UserDirectory;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 관리자인가 — 서버가 정하는 유일한 판정 (계획 2026-12-02-admin-base). 관리자는 .env 의 ADMIN_LOGIN_IDS 에 적힌 로그인 ID 의 계정이다.
 * 사용자ID 는 인증 주체에서만 받는다(요청에 실린 값을 넘기지 않는다). 캐시 없이 매번 읽는다 — 로그인 ID 가 바뀌거나 계정이 지워지면 바로 반영된다.
 * 역할 컬럼은 정의서에 반영된 뒤 다시 정한다 (decisions.md 2026-12-02)
 */
@Component
@RequiredArgsConstructor
public class AdminChecker {

	private final AppProperties props;

	private final UserDirectory userDirectory;

	public boolean isAdmin(String userId) {
		return userDirectory.hasAnyLoginId(userId, props.adminLoginIds());
	}

}
