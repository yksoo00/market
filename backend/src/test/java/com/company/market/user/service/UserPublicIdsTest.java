package com.company.market.user.service;

import java.util.List;
import java.util.Map;

import com.company.market.TestInfraConfiguration;
import com.company.market.common.crypto.PiiHasher;
import com.company.market.user.domain.User;
import com.company.market.user.domain.UserKind;
import com.company.market.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;

/** 공개용 식별자(uid) ↔ 로그인 아이디 변환 (계획 2026-12-02-public-user-id) */
@Import(TestInfraConfiguration.class)
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class UserPublicIdsTest {

	@Autowired
	UserRepository users;

	@Autowired
	PiiHasher hasher;

	@Autowired
	UserPublicIds publicIds;

	String uidA;

	String uidB;

	private User save(String loginId, String phone) {
		return users.saveAndFlush(User.builder().kind(UserKind.PERSONAL).loginId(loginId).passwordHash("$2a$12$hash")
			.nickname(loginId).email(loginId + "@example.com").name("홍길동").phone(phone).phoneHash(hasher.hash(phone)).build());
	}

	@BeforeEach
	void setUp() {
		uidA = save("pubida1", "01012340101").getId();
		uidB = save("pubidb1", "01012340102").getId();
	}

	@Test
	@DisplayName("로그인 아이디 → uid. 없는 아이디는 null")
	void publicIdOfLoginId() {
		assertThat(publicIds.publicIdOf("pubida1")).isEqualTo(uidA);
		assertThat(publicIds.publicIdOf("nosuchuser")).isNull();
		assertThat(publicIds.publicIdOf(null)).isNull();
	}

	@Test
	@DisplayName("여럿을 한 번에 — 있는 것만 담긴다")
	void publicIdsOfMany() {
		Map<String, String> map = publicIds.publicIdsOf(List.of("pubida1", "pubidb1", "nosuchuser"));
		assertThat(map).containsOnly(Map.entry("pubida1", uidA), Map.entry("pubidb1", uidB));
		assertThat(publicIds.publicIdsOf(List.of())).isEmpty();
	}

	@Test
	@DisplayName("uid → 로그인 아이디. 로그인 아이디·없는 uid·빈 값·null·경로 문자는 empty (존재 여부를 구분하지 않는다)")
	void loginIdOfPublicId() {
		assertThat(publicIds.loginIdOf(uidA)).contains("pubida1");
		assertThat(publicIds.loginIdOf("pubida1")).isEmpty();
		assertThat(publicIds.loginIdOf("UP000000000")).isEmpty();
		assertThat(publicIds.loginIdOf("")).isEmpty();
		assertThat(publicIds.loginIdOf(null)).isEmpty();
		assertThat(publicIds.loginIdOf("../x")).isEmpty();
	}

}
