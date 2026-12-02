package com.company.market.common.auth;

import com.company.market.common.config.AppProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/** access 토큰의 subject 는 로그인 아이디다 (계획 2026-12-02-uid-to-user-id) — 옛 uid 형식과 이상한 값은 거절한다 */
class JwtProviderTest {

	private final JwtProvider jwt = new JwtProvider(new AppProperties("local", new AppProperties.Jwt("0123456789012345678901234567890123", 15, 30),
			null, null, "http://localhost:3000", null, true, null, null));

	@ParameterizedTest
	@ValueSource(strings = { "keyuser1", "1234567890", "a", "abcdefghij0123456789", "BusinessOne" })
	@DisplayName("로그인 아이디 형식(영문·숫자 1~20자, 옛 기업 계정은 사업자번호 숫자)의 subject 는 통과한다")
	void loginIdSubjectIsAccepted(String subject) {
		assertThat(jwt.parse(jwt.createAccessToken(subject))).get().extracting(t -> t.user().id()).isEqualTo(subject);
	}

	@ParameterizedTest
	@ValueSource(strings = { "", " ", "../x", "a b", "abcdefghij01234567890", "user:1", "user*", "UP261008001", "UT000000001" })
	@DisplayName("빈 값·공백·경로 문자·21자·옛 uid 형식(UP·UT + 숫자 9자리)은 거절한다 — 옛 토큰은 다시 로그인")
	void otherSubjectsAreRejected(String subject) {
		assertThat(jwt.parse(jwt.createAccessToken(subject))).isEmpty();
	}

}
