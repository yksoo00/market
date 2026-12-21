package com.company.market.user.controller;

import java.util.Objects;
import java.util.Set;

import com.company.market.TestInfraConfiguration;
import com.company.market.user.domain.User;
import com.company.market.user.domain.UserKind;
import com.company.market.user.repository.UserRepository;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 마이페이지 개인정보 수정: 비밀번호 재확인 → 조회·수정·기업 담당자 변경. 실제 Postgres·Redis 위에서 HTTP 경계까지 */
@Import(TestInfraConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ProfileApiTest {

	static final String PASSWORD = "Correct-horse-1!";

	static final String PERSONAL_BODY = """
			{"email":"new@example.com","nickname":"새별명","nicknameUsage":"Y","address":"부산","contactMethod":"3"}""";

	static final String BUSINESS_BODY = """
			{"email":"biz@example.com","contactMethod":"2","companyTel":"0212345678","companyAddress":"대전"}""";

	@Autowired
	MockMvc mvc;

	@Autowired
	UserRepository users;

	@Autowired
	PasswordEncoder passwordEncoder;

	@Autowired
	StringRedisTemplate redis;

	@Autowired
	JdbcTemplate jdbc;

	@BeforeEach
	void setUp() {
		users.save(User.builder().kind(UserKind.PERSONAL).loginId("tester1").passwordHash(passwordEncoder.encode(PASSWORD))
			.nickname("테스터").nicknameUsage("Y").name("홍길동").phone("01012345678").email("tester1@example.com")
			.userAddress("서울").contactMethod("1").build());
		users.save(User.builder().kind(UserKind.PERSONAL).loginId("other1").passwordHash(passwordEncoder.encode(PASSWORD))
			.nickname("남의별명").nicknameUsage("Y").name("김철수").phone("01099998888").email("other@example.com").build());
		users.save(User.builder().kind(UserKind.BUSINESS).loginId("acme01").passwordHash(passwordEncoder.encode(PASSWORD))
			.name("담당자").phone("01055556666").email("owner@biz.example").busRegId("1234567890").companyType("corporate")
			.companyName("테스트상사").companyOpenDate("20200101").companyAddress("서울").build());
	}

	@AfterEach
	void tearDown() {
		jdbc.update("delete from trd_user_info");
		Objects.requireNonNull(redis.getConnectionFactory()).getConnection().serverCommands().flushDb();
	}

	// --- helpers ---

	Cookie login(String loginId) throws Exception {
		String path = loginId.startsWith("acme") ? "/api/v1/auth/login/business" : "/api/v1/auth/login";
		var result = mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"loginId":"%s","password":"%s","remember":true}""".formatted(loginId, PASSWORD)))
			.andExpect(status().isOk()).andReturn();
		return new Cookie("access_token", Objects.requireNonNull(result.getResponse().getCookie("access_token")).getValue());
	}

	ResultActions reauth(Cookie access, String password) throws Exception {
		return mvc.perform(post("/api/v1/users/me/reauth").cookie(access).contentType(MediaType.APPLICATION_JSON)
			.content("""
					{"password":"%s"}""".formatted(password)));
	}

	Cookie loginAndReauth(String loginId) throws Exception {
		Cookie access = login(loginId);
		reauth(access, PASSWORD).andExpect(status().isNoContent());
		return access;
	}

	ResultActions patchJson(String path, Cookie access, String body) throws Exception {
		return mvc.perform(patch(path).cookie(access).contentType(MediaType.APPLICATION_JSON).content(body));
	}

	@Nested
	@DisplayName("비밀번호 재확인")
	class Reauth {

		@Test
		@DisplayName("맞는 비밀번호면 204 와 세션 단위 통과 표시(10분 이하)")
		void reauthOk() throws Exception {
			reauth(login("tester1"), PASSWORD).andExpect(status().isNoContent());

			Set<String> keys = redis.keys("reauth:sid:*");
			assertThat(keys).hasSize(1);
			assertThat(redis.getExpire(keys.iterator().next())).isBetween(1L, 600L);
		}

		@Test
		@DisplayName("틀린 비밀번호는 400 REAUTH_PASSWORD_MISMATCH + password 칸")
		void reauthWrongPassword() throws Exception {
			reauth(login("tester1"), "Wrong-pass-1!").andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("REAUTH_PASSWORD_MISMATCH"))
				.andExpect(jsonPath("$.fields.password").exists());
		}

		@Test
		@DisplayName("5번 틀리면 맞는 비밀번호도 429 REAUTH_LOCKED")
		void reauthLocksAfterFive() throws Exception {
			Cookie access = login("tester1");
			for (int i = 0; i < 5; i++) {
				reauth(access, "Wrong-pass-1!").andExpect(status().isBadRequest());
			}
			reauth(access, PASSWORD).andExpect(status().isTooManyRequests())
				.andExpect(jsonPath("$.code").value("REAUTH_LOCKED"));
		}

		@Test
		@DisplayName("재확인 잠금은 로그인을 잠그지 않는다")
		void reauthLockDoesNotLockLogin() throws Exception {
			Cookie access = login("tester1");
			for (int i = 0; i < 5; i++) {
				reauth(access, "Wrong-pass-1!");
			}
			login("tester1");
		}

		@Test
		@DisplayName("로그인하지 않으면 401")
		void reauthRequiresLogin() throws Exception {
			mvc.perform(post("/api/v1/users/me/reauth").contentType(MediaType.APPLICATION_JSON).content("""
					{"password":"x"}""")).andExpect(status().isUnauthorized());
		}

		@Test
		@DisplayName("다른 세션에서 재확인한 표시로는 열리지 않는다")
		void otherSessionNotReauthed() throws Exception {
			Cookie a = login("tester1");
			Cookie b = login("tester1");
			reauth(a, PASSWORD).andExpect(status().isNoContent());

			mvc.perform(get("/api/v1/users/me/profile").cookie(a)).andExpect(status().isOk());
			mvc.perform(get("/api/v1/users/me/profile").cookie(b)).andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("REAUTH_REQUIRED"));
		}

	}

	@Nested
	@DisplayName("조회")
	class Get {

		@Test
		@DisplayName("재확인 없이 조회·수정·담당자 변경은 403 REAUTH_REQUIRED")
		void profileRequiresReauth() throws Exception {
			Cookie personal = login("tester1");
			Cookie business = login("acme01");
			mvc.perform(get("/api/v1/users/me/profile").cookie(personal)).andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("REAUTH_REQUIRED"));
			patchJson("/api/v1/users/me/profile/personal", personal, PERSONAL_BODY).andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("REAUTH_REQUIRED"));
			patchJson("/api/v1/users/me/profile/business", business, BUSINESS_BODY).andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("REAUTH_REQUIRED"));
			patchJson("/api/v1/users/me/manager", business, """
					{"verificationToken":"stub-verification-token","name":"새담당","phone":"01011112222","email":"m@biz.example"}""")
				.andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("REAUTH_REQUIRED"));
		}

		@Test
		@DisplayName("개인: 실명·가린 휴대폰·이메일·별명. 로그인 아이디와 원래 휴대폰 번호는 없다")
		void personalProfile() throws Exception {
			String body = mvc.perform(get("/api/v1/users/me/profile").cookie(loginAndReauth("tester1")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.kind").value("PERSONAL"))
				.andExpect(jsonPath("$.data.name").value("홍길동"))
				.andExpect(jsonPath("$.data.phoneMasked").value("010-****-5678"))
				.andExpect(jsonPath("$.data.email").value("tester1@example.com"))
				.andExpect(jsonPath("$.data.nickname").value("테스터"))
				.andExpect(jsonPath("$.data.address").value("서울"))
				.andExpect(jsonPath("$.data.companyName").doesNotExist())
				.andReturn().getResponse().getContentAsString();
			assertThat(body).doesNotContain("tester1\"").doesNotContain("01012345678").doesNotContain("password");
		}

		@Test
		@DisplayName("기업: 회사 정보와 담당자")
		void businessProfile() throws Exception {
			mvc.perform(get("/api/v1/users/me/profile").cookie(loginAndReauth("acme01")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.kind").value("BUSINESS"))
				.andExpect(jsonPath("$.data.companyName").value("테스트상사"))
				.andExpect(jsonPath("$.data.busRegId").value("1234567890"))
				.andExpect(jsonPath("$.data.managerName").value("담당자"))
				.andExpect(jsonPath("$.data.phoneMasked").value("010-****-6666"))
				.andExpect(jsonPath("$.data.companyAddress").value("서울"))
				.andExpect(jsonPath("$.data.name").doesNotExist());
		}

	}

	@Nested
	@DisplayName("개인 수정")
	class UpdatePersonal {

		@Test
		@DisplayName("이메일·별명·주소·연락 수단이 바뀌고 표시 이름도 새 별명")
		void updatePersonal() throws Exception {
			Cookie access = loginAndReauth("tester1");
			patchJson("/api/v1/users/me/profile/personal", access, PERSONAL_BODY).andExpect(status().isOk())
				.andExpect(jsonPath("$.data.email").value("new@example.com"))
				.andExpect(jsonPath("$.data.nickname").value("새별명"))
				.andExpect(jsonPath("$.data.address").value("부산"))
				.andExpect(jsonPath("$.data.contactMethod").value("3"));

			User saved = users.findByLoginId("tester1").orElseThrow();
			assertThat(saved.getEmail()).isEqualTo("new@example.com");
			assertThat(saved.getName()).isEqualTo("홍길동");
			assertThat(saved.getPhone()).isEqualTo("01012345678");
			mvc.perform(get("/api/v1/users/me").cookie(access)).andExpect(jsonPath("$.data.nickname").value("새별명"));
		}

		@Test
		@DisplayName("지금 별명을 그대로 저장해도 중복이 아니다")
		void keepOwnNickname() throws Exception {
			patchJson("/api/v1/users/me/profile/personal", loginAndReauth("tester1"), """
					{"email":"tester1@example.com","nickname":"테스터","nicknameUsage":"Y","address":"","contactMethod":"1"}""")
				.andExpect(status().isOk());
		}

		@Test
		@DisplayName("다른 사람이 쓰는 별명은 409")
		void duplicateNickname() throws Exception {
			patchJson("/api/v1/users/me/profile/personal", loginAndReauth("tester1"), """
					{"email":"tester1@example.com","nickname":"남의별명","nicknameUsage":"Y","contactMethod":"1"}""")
				.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DUPLICATE_NICKNAME"));
		}

		@Test
		@DisplayName("사용 안 함(N)이면 보낸 별명은 저장하지 않고, 이메일은 소문자로 저장한다")
		void nicknameOffIgnoresSentNicknameAndEmailLowercased() throws Exception {
			patchJson("/api/v1/users/me/profile/personal", loginAndReauth("tester1"), """
					{"email":"New.Mail@Example.COM","nickname":"남의별명","nicknameUsage":"N","contactMethod":"1"}""")
				.andExpect(status().isOk()).andExpect(jsonPath("$.data.nickname").value("테스터"))
				.andExpect(jsonPath("$.data.email").value("new.mail@example.com"));
		}

		@Test
		@DisplayName("별명 사용(Y)인데 별명이 비면 400 nickname")
		void nicknameRequiredWhenUsed() throws Exception {
			patchJson("/api/v1/users/me/profile/personal", loginAndReauth("tester1"), """
					{"email":"tester1@example.com","nickname":"","nicknameUsage":"Y","contactMethod":"1"}""")
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.fields.nickname").exists());
		}

		@Test
		@DisplayName("별명 사용 안 함(N)이면 별명을 비워도 되고 저장된 별명은 남는다")
		void nicknameOffKeepsStored() throws Exception {
			patchJson("/api/v1/users/me/profile/personal", loginAndReauth("tester1"), """
					{"email":"tester1@example.com","nicknameUsage":"N","contactMethod":"1"}""")
				.andExpect(status().isOk()).andExpect(jsonPath("$.data.nickname").value("테스터"))
				.andExpect(jsonPath("$.data.nicknameUsage").value("N"));
		}

		@Test
		@DisplayName("이메일 형식·연락 수단이 틀리면 400 과 칸별 문구")
		void personalValidation() throws Exception {
			patchJson("/api/v1/users/me/profile/personal", loginAndReauth("tester1"), """
					{"email":"not-mail","nickname":"테스터","nicknameUsage":"Y","contactMethod":"4"}""")
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.fields.email").exists())
				.andExpect(jsonPath("$.fields.contactMethod").exists());
		}

		@Test
		@DisplayName("바꿀 수 없는 칸(실명·휴대폰·회사명)을 보내면 무시하지 않고 400")
		void immutableFieldRejected() throws Exception {
			Cookie personal = loginAndReauth("tester1");
			patchJson("/api/v1/users/me/profile/personal", personal, """
					{"email":"a@example.com","nicknameUsage":"N","contactMethod":"1","name":"이몽룡"}""")
				.andExpect(status().isBadRequest());
			patchJson("/api/v1/users/me/profile/personal", personal, """
					{"email":"a@example.com","nicknameUsage":"N","contactMethod":"1","phone":"01000000000"}""")
				.andExpect(status().isBadRequest());
			patchJson("/api/v1/users/me/profile/business", loginAndReauth("acme01"), """
					{"email":"b@example.com","contactMethod":"1","companyAddress":"대전","companyName":"딴회사"}""")
				.andExpect(status().isBadRequest());

			User saved = users.findByLoginId("tester1").orElseThrow();
			assertThat(saved.getName()).isEqualTo("홍길동");
			assertThat(users.findByLoginId("acme01").orElseThrow().getCompanyName()).isEqualTo("테스트상사");
		}

		@Test
		@DisplayName("계정 종류와 다른 경로는 403")
		void wrongKindForbidden() throws Exception {
			patchJson("/api/v1/users/me/profile/business", loginAndReauth("tester1"), BUSINESS_BODY)
				.andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
			patchJson("/api/v1/users/me/profile/personal", loginAndReauth("acme01"), PERSONAL_BODY)
				.andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
		}

	}

	@Nested
	@DisplayName("기업 수정·담당자 변경")
	class Business {

		@Test
		@DisplayName("이메일·연락 수단·회사 전화·회사 주소가 바뀐다")
		void updateBusiness() throws Exception {
			patchJson("/api/v1/users/me/profile/business", loginAndReauth("acme01"), BUSINESS_BODY).andExpect(status().isOk())
				.andExpect(jsonPath("$.data.email").value("biz@example.com"))
				.andExpect(jsonPath("$.data.contactMethod").value("2"))
				.andExpect(jsonPath("$.data.companyTel").value("0212345678"))
				.andExpect(jsonPath("$.data.companyAddress").value("대전"))
				.andExpect(jsonPath("$.data.companyName").value("테스트상사"));
		}

		@Test
		@DisplayName("개인 계정의 담당자 변경은 403")
		void managerPersonalForbidden() throws Exception {
			patchJson("/api/v1/users/me/manager", loginAndReauth("tester1"), """
					{"verificationToken":"stub-verification-token","name":"새담당","phone":"01011112222","email":"m@biz.example"}""")
				.andExpect(status().isForbidden());
		}

		@Test
		@DisplayName("본인인증이 안 되면 410 VERIFICATION_EXPIRED 이고 바뀌지 않는다")
		void managerBadToken() throws Exception {
			patchJson("/api/v1/users/me/manager", loginAndReauth("acme01"), """
					{"verificationToken":"bogus","name":"새담당","phone":"01011112222","email":"m@biz.example"}""")
				.andExpect(status().isGone()).andExpect(jsonPath("$.code").value("VERIFICATION_EXPIRED"));
			assertThat(users.findByLoginId("acme01").orElseThrow().getName()).isEqualTo("담당자");
		}

		@Test
		@DisplayName("본인인증 뒤 담당자 이름·휴대폰·이메일이 한 번에 바뀐다")
		void managerChanged() throws Exception {
			patchJson("/api/v1/users/me/manager", loginAndReauth("acme01"), """
					{"verificationToken":"stub-verification-token","name":"새담당","phone":"01011112222","email":"m@biz.example"}""")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.managerName").value("새담당"))
				.andExpect(jsonPath("$.data.phoneMasked").value("010-****-2222"))
				.andExpect(jsonPath("$.data.email").value("m@biz.example"));
			User saved = users.findByLoginId("acme01").orElseThrow();
			assertThat(saved.getPhone()).isEqualTo("01011112222");
		}

	}

}
