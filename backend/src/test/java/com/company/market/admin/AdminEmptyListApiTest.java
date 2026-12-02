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

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 관리자 목록이 비어 있으면 아무도 관리자가 아니다 (계획 2026-12-02-admin-base Review Focus) */
@Import(TestInfraConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = "app.admin-login-ids=")
class AdminEmptyListApiTest {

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

	@AfterEach
	void cleanUp() {
		jdbc.update("delete from trd_user_info");
	}

	@Test
	@DisplayName("목록이 비면 어느 계정도 403, me.admin 은 false")
	void emptyListMeansNoAdmin() throws Exception {
		String id = users.saveAndFlush(User.builder().kind(UserKind.PERSONAL).loginId("adminone").passwordHash("$2a$12$hash")
			.nickname("adminone").nicknameUsage("Y").email("adminone@example.com").name("홍길동").phone("01012340013")
			.phoneHash(hasher.hash("01012340013")).build()).getLoginId();
		Cookie cookie = new Cookie(AuthCookies.ACCESS, jwtProvider.createAccessToken(id));

		mvc.perform(get("/api/v1/admin/check").cookie(cookie)).andExpect(status().isForbidden());
		mvc.perform(get("/api/v1/users/me").cookie(cookie)).andExpect(jsonPath("$.data.admin").value(false));
	}

}
