package com.company.market.common.auth;

import java.util.List;

import com.company.market.TestInfraConfiguration;
import com.company.market.common.config.AppProperties;
import com.company.market.common.crypto.PiiHasher;
import com.company.market.user.domain.User;
import com.company.market.user.domain.UserKind;
import com.company.market.user.repository.UserRepository;
import com.company.market.user.service.UserDirectory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;

/** 관리자 판정 (계획 2026-12-02-admin-base) — 목록은 실제 설정이 아니라 테스트가 직접 넣는다 */
@Import(TestInfraConfiguration.class)
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class AdminCheckerTest {

	@Autowired
	UserRepository users;

	@Autowired
	UserDirectory userDirectory;

	@Autowired
	PiiHasher hasher;

	String userId;

	@BeforeEach
	void setUp() {
		userId = users.saveAndFlush(User.builder().kind(UserKind.PERSONAL).loginId("adminchk1").passwordHash("$2a$12$hash")
			.nickname("adminchk1").email("adminchk1@example.com").name("홍길동").phone("01012348888")
			.phoneHash(hasher.hash("01012348888")).build()).getLoginId();
	}

	private AdminChecker checker(List<String> adminLoginIds) {
		return new AdminChecker(new AppProperties("local", null, null, null, "http://localhost:3000", null, true, null, adminLoginIds),
				userDirectory);
	}

	@Test
	@DisplayName("로그인 ID 가 목록에 있으면 관리자, 목록에 없으면 아니다")
	void matchesListedLoginId() {
		assertThat(checker(List.of("adminchk1")).isAdmin(userId)).isTrue();
		assertThat(checker(List.of("someoneelse", "adminchk1")).isAdmin(userId)).isTrue();
		assertThat(checker(List.of("someoneelse")).isAdmin(userId)).isFalse();
	}

	@Test
	@DisplayName("목록에 대소문자·앞뒤 공백이 섞여도 판정된다")
	void listIsNormalized() {
		assertThat(checker(List.of("  ADMINCHK1 ")).isAdmin(userId)).isTrue();
	}

	@Test
	@DisplayName("목록이 비었거나 없으면 아무도 관리자가 아니다")
	void emptyListMeansNoAdmin() {
		assertThat(checker(List.of()).isAdmin(userId)).isFalse();
		assertThat(checker(null).isAdmin(userId)).isFalse();
		assertThat(checker(List.of(" ", "")).isAdmin(userId)).isFalse();
	}

	@Test
	@DisplayName("이미 읽은 로그인 ID 로도 판정한다 (me 가 사용자를 두 번 읽지 않게) — 정리된 목록과 정확히 같을 때만")
	void matchesAlreadyLoadedLoginId() {
		AdminChecker checker = checker(List.of(" ADMINCHK1 "));
		assertThat(checker.isAdminLoginId("adminchk1")).isTrue();
		assertThat(checker.isAdminLoginId("AdminChk1")).isFalse();
		assertThat(checker.isAdminLoginId("other")).isFalse();
		assertThat(checker.isAdminLoginId(null)).isFalse();
	}

	@Test
	@DisplayName("사용자ID 가 null 이거나 없는 사용자면 관리자가 아니다")
	void unknownUserIsNotAdmin() {
		AdminChecker checker = checker(List.of("adminchk1"));
		assertThat(checker.isAdmin(null)).isFalse();
		assertThat(checker.isAdmin("NOSUCHUSER1")).isFalse();
	}

}
