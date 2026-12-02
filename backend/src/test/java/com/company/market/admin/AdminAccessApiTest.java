package com.company.market.admin;

import com.company.market.TestInfraConfiguration;
import com.company.market.common.auth.AuthCookies;
import com.company.market.common.auth.JwtProvider;
import com.company.market.common.crypto.PiiHasher;
import com.company.market.user.domain.User;
import com.company.market.user.domain.UserKind;
import com.company.market.user.repository.UserRepository;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 관리자 관문과 확인 API, me.admin (계획 2026-12-02-admin-base). 관리자 목록은 테스트 설정으로 지정한다 */
@Import(TestInfraConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = "app.admin-login-ids= AdminOne ,")
class AdminAccessApiTest {

	@Autowired
	MockMvc mvc;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	UserRepository users;

	@Autowired
	PiiHasher hasher;

	@Autowired
	JwtProvider jwtProvider;

	String adminId;

	String plainId;

	Cookie admin;

	Cookie plain;

	@BeforeEach
	void setUp() {
		cleanUp();
		adminId = newUser("adminone", "01012340011");
		plainId = newUser("plainone", "01012340012");
		admin = new Cookie(AuthCookies.ACCESS, jwtProvider.createAccessToken(adminId));
		plain = new Cookie(AuthCookies.ACCESS, jwtProvider.createAccessToken(plainId));
	}

	@AfterEach
	void cleanUp() {
		jdbc.update("delete from trd_user_info");
	}

	private String newUser(String loginId, String phone) {
		return users.saveAndFlush(User.builder().kind(UserKind.PERSONAL).loginId(loginId).passwordHash("$2a$12$hash")
			.nickname(loginId).nicknameUsage("Y").email(loginId + "@example.com").name("홍길동").phone(phone)
			.phoneHash(hasher.hash(phone)).build()).getLoginId();
	}

	@Test
	@DisplayName("관리자는 확인 API 204 (목록의 대소문자·공백은 정리된다)")
	void adminGets204() throws Exception {
		mvc.perform(get("/api/v1/admin/check").cookie(admin)).andExpect(status().isNoContent());
	}

	@Test
	@DisplayName("관리자가 아닌 로그인 사용자는 403 FORBIDDEN")
	void nonAdminGets403() throws Exception {
		mvc.perform(get("/api/v1/admin/check").cookie(plain)).andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("FORBIDDEN"));
	}

	@Test
	@DisplayName("비로그인은 403 이 아니라 401")
	void anonymousGets401() throws Exception {
		mvc.perform(get("/api/v1/admin/check")).andExpect(status().isUnauthorized());
		// 관리자 경로 아래의 아직 없는 주소도 로그인이 먼저다 — 관문이 인증보다 먼저 열리지 않는다
		mvc.perform(get("/api/v1/admin/anything")).andExpect(status().isUnauthorized());
	}

	@Test
	@DisplayName("me.admin 은 관리자만 true 이고, 응답에 로그인 ID·목록이 없다")
	void meShowsAdminFlag() throws Exception {
		mvc.perform(get("/api/v1/users/me").cookie(admin)).andExpect(status().isOk())
			.andExpect(jsonPath("$.data.admin").value(true))
			.andExpect(content().string(not(containsString("loginId"))));
		mvc.perform(get("/api/v1/users/me").cookie(plain)).andExpect(status().isOk())
			.andExpect(jsonPath("$.data.admin").value(false));
	}

	@Test
	@DisplayName("요청에 실린 userId(헤더·쿼리)로는 관리자가 될 수 없다 — 인증 주체만 본다")
	void forgedUserIdDoesNotMakeAdmin() throws Exception {
		mvc.perform(get("/api/v1/admin/check").cookie(plain).header("X-User-Id", adminId)).andExpect(status().isForbidden());
		mvc.perform(get("/api/v1/admin/check").param("userId", adminId).cookie(plain)).andExpect(status().isForbidden());
	}

}
