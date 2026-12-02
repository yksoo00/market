package com.company.market.user.controller;

import java.util.List;
import java.util.Objects;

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
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 로그인 → refresh → 로그아웃 → 내 정보. 실제 Postgres·Redis 위에서 HTTP 경계까지 */
@Import(TestInfraConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@ExtendWith(OutputCaptureExtension.class)
class AuthApiTest {

	static final String PASSWORD = "Correct-horse-1!";

	static final String APP_ORIGIN = "http://localhost:3000";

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

	@Value("${app.jwt.secret}")
	String jwtSecret;

	User personal;

	@BeforeEach
	void setUp() {
		personal = users.save(User.builder()
			.kind(UserKind.PERSONAL)
			.loginId("tester1")
			.passwordHash(passwordEncoder.encode(PASSWORD))
			.nickname("테스터")
			.nicknameUsage("Y")
			.name("홍길동")
			.email("tester1@example.com")
			.build());
	}

	@AfterEach
	void tearDown() {
		jdbc.update("delete from trd_user_info");
		Objects.requireNonNull(redis.getConnectionFactory()).getConnection().serverCommands().flushDb();
	}

	// --- helpers ---

	MockHttpServletRequestBuilder loginRequest(String loginId, String password, boolean remember) {
		// Origin 없음 = Bruno·서버 간 호출. 브라우저 출처 검사는 아래 CSRF 테스트에서
		return post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
			.content("""
					{"loginId":"%s","password":"%s","remember":%s}""".formatted(loginId, password, remember));
	}

	MvcResult loginOk() throws Exception {
		return mvc.perform(loginRequest("tester1", PASSWORD, true)).andExpect(status().isOk()).andReturn();
	}

	static String cookieValue(MvcResult result, String name) {
		Cookie c = result.getResponse().getCookie(name);
		return c == null ? null : c.getValue();
	}

	static String setCookieHeader(MvcResult result, String name) {
		List<String> headers = result.getResponse().getHeaders(HttpHeaders.SET_COOKIE);
		return headers.stream().filter(h -> h.startsWith(name + "=")).findFirst().orElseThrow();
	}

	@Nested
	@DisplayName("로그인")
	class Login {

		@Test
		@DisplayName("성공하면 userId 와 httpOnly·Secure·Lax 쿠키 두 개를 준다")
		void success() throws Exception {
			MvcResult r = loginOk();

			assertThat(r.getResponse().getContentAsString()).contains("\"ok\":true").contains(personal.getLoginId().toString());
			String access = setCookieHeader(r, "access_token");
			String refresh = setCookieHeader(r, "refresh_token");
			assertThat(access).contains("HttpOnly").contains("Secure").contains("SameSite=Lax").contains("Path=/;").doesNotContain("Domain=");
			assertThat(refresh).contains("HttpOnly").contains("Secure").contains("Path=/api/v1/auth").contains("Max-Age=");
			assertThat(cookieValue(r, "refresh_token")).startsWith(personal.getLoginId().toString() + ".");
		}

		@Test
		@DisplayName("remember 가 아니면 refresh 는 세션 쿠키(Max-Age 없음)")
		void sessionCookieWithoutRemember() throws Exception {
			MvcResult r = mvc.perform(loginRequest("tester1", PASSWORD, false)).andExpect(status().isOk()).andReturn();

			assertThat(setCookieHeader(r, "refresh_token")).doesNotContain("Max-Age");
		}

		@Test
		@DisplayName("비밀번호가 틀리든 아이디가 없든 같은 401 INVALID_CREDENTIALS")
		void wrongCredentialsLookTheSame() throws Exception {
			String wrongPw = mvc.perform(loginRequest("tester1", "nope-nope-1!", true)).andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS")).andReturn().getResponse().getContentAsString();
			String noUser = mvc.perform(loginRequest("nobody9", PASSWORD, true)).andExpect(status().isUnauthorized())
				.andReturn().getResponse().getContentAsString();

			assertThat(noUser).isEqualTo(wrongPw);
		}

		@Test
		@DisplayName("입력이 비면 400 VALIDATION 과 필드별 문구")
		void validation() throws Exception {
			mvc.perform(loginRequest("", "", true))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.ok").value(false))
				.andExpect(jsonPath("$.code").value("VALIDATION"))
				.andExpect(jsonPath("$.fields.loginId").isString())
				.andExpect(jsonPath("$.fields.password").isString());
		}

		@Test
		@DisplayName("우리 프론트 출처의 POST 는 통과, 다른 출처는 403 (CSRF)")
		void originCheck() throws Exception {
			mvc.perform(loginRequest("tester1", PASSWORD, true).header(HttpHeaders.ORIGIN, APP_ORIGIN)).andExpect(status().isOk());
			mvc.perform(loginRequest("tester1", PASSWORD, true).header(HttpHeaders.ORIGIN, "https://evil.example"))
				.andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
		}

	}

	@Nested
	@DisplayName("기업 로그인")
	class BusinessLogin {

		@Test
		@DisplayName("기업 아이디 + 비밀번호로 로그인된다")
		void success() throws Exception {
			User owner = users.save(User.builder().kind(UserKind.BUSINESS).loginId("acme01")
				.passwordHash(passwordEncoder.encode(PASSWORD)).name("담당자").email("owner@biz.example")
				.busRegId("1234567890").companyType("corporate").companyName("테스트상사")
				.companyOpenDate("20200101").companyAddress("서울").build());

			mvc.perform(post("/api/v1/auth/login/business").contentType(MediaType.APPLICATION_JSON)
					.content("""
							{"loginId":"acme01","password":"%s","remember":true}""".formatted(PASSWORD)))
				.andExpect(status().isOk()).andExpect(jsonPath("$.data.userId").value(owner.getLoginId().toString()));
		}

		@Test
		@DisplayName("없는 아이디·개인 계정 아이디는 401 INVALID_CREDENTIALS")
		void unknownOrPersonal() throws Exception {
			mvc.perform(post("/api/v1/auth/login/business").contentType(MediaType.APPLICATION_JSON)
					.content("""
							{"loginId":"nobody01","password":"%s","remember":true}""".formatted(PASSWORD)))
				.andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
			// setUp 의 개인 계정은 비밀번호가 맞아도 기업 탭으로 안 된다
			mvc.perform(post("/api/v1/auth/login/business").contentType(MediaType.APPLICATION_JSON)
					.content("""
							{"loginId":"tester1","password":"%s","remember":true}""".formatted(PASSWORD)))
				.andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
		}

	}

	@Nested
	@DisplayName("refresh")
	class Refresh {

		@Test
		@DisplayName("회전: 새 토큰을 준다. 유예(30초) 지난 옛 토큰 재사용은 탈취로 보고 새 토큰까지 무효화")
		void rotationAndReuseDetection() throws Exception {
			String first = cookieValue(loginOk(), "refresh_token");

			MvcResult r2 = mvc.perform(post("/api/v1/auth/refresh").cookie(new Cookie("refresh_token", first)))
				.andExpect(status().isOk()).andReturn();
			String second = cookieValue(r2, "refresh_token");
			assertThat(second).isNotEqualTo(first);
			assertThat(cookieValue(r2, "access_token")).isNotBlank();

			// 30초 유예가 지난 상황: 직전 해시 키를 지운다
			redis.delete(redis.keys("session:*:prev"));
			// 옛 토큰 재사용 → 401, 그리고 그 사용자의 세션 전부 삭제
			mvc.perform(post("/api/v1/auth/refresh").cookie(new Cookie("refresh_token", first))).andExpect(status().isUnauthorized());
			mvc.perform(post("/api/v1/auth/refresh").cookie(new Cookie("refresh_token", second))).andExpect(status().isUnauthorized());
		}

		@Test
		@DisplayName("회전 직후 30초 안에 옛 토큰이 다시 오면(탭 여러 개가 동시에 refresh) 탈취로 보지 않고 새 토큰을 준다")
		void graceForParallelRefresh() throws Exception {
			String first = cookieValue(loginOk(), "refresh_token");
			mvc.perform(post("/api/v1/auth/refresh").cookie(new Cookie("refresh_token", first))).andExpect(status().isOk());

			MvcResult again = mvc.perform(post("/api/v1/auth/refresh").cookie(new Cookie("refresh_token", first))).andExpect(status().isOk()).andReturn();
			// 세션은 살아 있다: 방금 받은 토큰으로 계속 회전 가능
			mvc.perform(post("/api/v1/auth/refresh").cookie(new Cookie("refresh_token", cookieValue(again, "refresh_token")))).andExpect(status().isOk());
		}

		@Test
		@DisplayName("remember 없이 로그인했으면 회전 뒤에도 세션 쿠키로 유지된다")
		void keepsSessionCookieAcrossRotation() throws Exception {
			MvcResult login = mvc.perform(loginRequest("tester1", PASSWORD, false)).andExpect(status().isOk()).andReturn();

			MvcResult r = mvc.perform(post("/api/v1/auth/refresh").cookie(new Cookie("refresh_token", cookieValue(login, "refresh_token"))))
				.andExpect(status().isOk()).andReturn();
			assertThat(setCookieHeader(r, "refresh_token")).doesNotContain("Max-Age");
		}

		@Test
		@DisplayName("쿠키가 없거나 깨졌으면 401")
		void missingOrGarbage() throws Exception {
			mvc.perform(post("/api/v1/auth/refresh")).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("SESSION_EXPIRED"));
			mvc.perform(post("/api/v1/auth/refresh").cookie(new Cookie("refresh_token", "garbage"))).andExpect(status().isUnauthorized());
		}

	}

	@Nested
	@DisplayName("로그아웃")
	class Logout {

		@Test
		@DisplayName("204 와 쿠키 삭제, 그 뒤 refresh 는 401")
		void logout() throws Exception {
			String refresh = cookieValue(loginOk(), "refresh_token");

			mvc.perform(post("/api/v1/auth/logout").cookie(new Cookie("refresh_token", refresh)))
				.andExpect(status().isNoContent())
				.andExpect(cookie().maxAge("access_token", 0))
				.andExpect(cookie().maxAge("refresh_token", 0));
			mvc.perform(post("/api/v1/auth/refresh").cookie(new Cookie("refresh_token", refresh))).andExpect(status().isUnauthorized());
		}

		@Test
		@DisplayName("모든 기기 로그아웃은 로그인 상태에서만 (토큰 없으면 401, 500 아님)")
		void logoutAllRequiresLogin() throws Exception {
			mvc.perform(post("/api/v1/auth/logout-all")).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
		}

		@Test
		@DisplayName("모든 기기 로그아웃: 다른 기기의 refresh 도 죽는다")
		void logoutAll() throws Exception {
			MvcResult deviceA = loginOk();
			MvcResult deviceB = loginOk();

			mvc.perform(post("/api/v1/auth/logout-all").cookie(new Cookie("access_token", cookieValue(deviceA, "access_token"))))
				.andExpect(status().isNoContent());
			mvc.perform(post("/api/v1/auth/refresh").cookie(new Cookie("refresh_token", cookieValue(deviceB, "refresh_token"))))
				.andExpect(status().isUnauthorized());
		}

	}

	@Nested
	@DisplayName("내 정보")
	class Me {

		@Test
		@DisplayName("토큰 없으면 401 UNAUTHENTICATED (JSON 본문)")
		void unauthenticated() throws Exception {
			mvc.perform(get("/api/v1/users/me")).andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.ok").value(false)).andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
			mvc.perform(get("/api/v1/users/me").cookie(new Cookie("access_token", "not-a-jwt"))).andExpect(status().isUnauthorized());
		}

		@Test
		@DisplayName("보안 필터가 쓰는 오류 본문(401·403 출처)은 charset=UTF-8 을 밝힌다 — 없으면 Tomcat 이 ISO-8859-1 로 써 한글이 '?' 가 됨")
		void securityErrorBodyIsUtf8() throws Exception {
			// MockMvc 응답은 charset 이 없어도 UTF-8 로 써서 깨짐이 재현되지 않는다. 실제 Tomcat 이 보는 헤더로 검사한다
			mvc.perform(get("/api/v1/users/me")).andExpect(status().isUnauthorized())
				.andExpect(header().string(HttpHeaders.CONTENT_TYPE, "application/json;charset=UTF-8"))
				.andExpect(jsonPath("$.message").value("로그인이 필요합니다."));
			mvc.perform(loginRequest("tester1", PASSWORD, true).header(HttpHeaders.ORIGIN, "https://evil.example"))
				.andExpect(status().isForbidden())
				.andExpect(header().string(HttpHeaders.CONTENT_TYPE, "application/json;charset=UTF-8"))
				.andExpect(jsonPath("$.message").value("허용되지 않은 출처입니다."));
		}

		@Test
		@DisplayName("닉네임·종류만 주고 이름·이메일·휴대폰은 없다")
		void meWithoutPii() throws Exception {
			String access = cookieValue(loginOk(), "access_token");

			String body = mvc.perform(get("/api/v1/users/me").cookie(new Cookie("access_token", access)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.id").value(personal.getLoginId().toString()))
				.andExpect(jsonPath("$.data.kind").value("PERSONAL"))
				.andExpect(jsonPath("$.data.nickname").value("테스터"))
				.andReturn().getResponse().getContentAsString();
			assertThat(body).doesNotContain("email").doesNotContain("phone").doesNotContain("\"name\"");
		}

		@Test
		@DisplayName("role 클레임이 있는 옛 토큰도 인증된다")
		void legacyTokenWithRoleClaim() throws Exception {
			var key = new SecretKeySpec(jwtSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
			Instant now = Instant.now();
			var claims = JwtClaimsSet.builder().subject(personal.getLoginId().toString()).claim("role", "USER")
				.issuedAt(now).expiresAt(now.plusSeconds(600)).build();
			String token = new NimbusJwtEncoder(new ImmutableSecret<>(key))
				.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();

			mvc.perform(get("/api/v1/users/me").cookie(new Cookie("access_token", token))).andExpect(status().isOk())
				.andExpect(jsonPath("$.data.id").value(personal.getLoginId().toString()));
		}

	}

	@Nested
	@DisplayName("보안 이벤트 로그")
	class SecurityLogs {

		@Test
		@DisplayName("로그인 실패는 IP 만 남기고 계정(아이디·userId)·이메일은 남기지 않는다 — 사용자 값이 로그인 아이디라서 (2026-12-02)")
		void failureLogged(CapturedOutput output) throws Exception {
			mvc.perform(loginRequest("tester1", "wrong-wrong-1!", true).with(r -> { r.setRemoteAddr("10.1.2.3"); return r; }));

			assertThat(output).contains("로그인 실패 ip=10.1.2.3");
			assertThat(output.getOut()).doesNotContain("tester1").doesNotContain("tester1@example.com");
		}

		@Test
		@DisplayName("refresh 재사용 감지는 WARN 으로 userId 를 남긴다")
		void reuseDetectionLogged(CapturedOutput output) throws Exception {
			String first = cookieValue(loginOk(), "refresh_token");
			mvc.perform(post("/api/v1/auth/refresh").cookie(new Cookie("refresh_token", first)));
			redis.delete(redis.keys("session:*:prev"));

			mvc.perform(post("/api/v1/auth/refresh").cookie(new Cookie("refresh_token", first))).andExpect(status().isUnauthorized());
			assertThat(output).contains("WARN").contains("refresh 토큰 재사용 감지").contains("userId=" + personal.getLoginId());
		}

		@Test
		@DisplayName("로그 줄에는 requestId 가 붙고 메시지에 userId 가 남는다")
		void mdcInLogLine(CapturedOutput output) throws Exception {
			// 로그인 요청은 아직 인증 전이라 userId MDC 는 비고, 메시지 본문에 userId 가 남는지와 requestId 형식을 본다
			loginOk();
			assertThat(output.getOut()).containsPattern("\\[[0-9a-f-]{36},\\] .*로그인 userId=" + personal.getLoginId());
		}

	}

	@Nested
	@DisplayName("로그인 방어")
	class LoginDefense {

		static final String WRONG = "wrong-wrong-1!";

		String code(MockHttpServletRequestBuilder request) throws Exception {
			String body = mvc.perform(request).andReturn().getResponse().getContentAsString();
			var matcher = java.util.regex.Pattern.compile("\"code\":\"([A-Z_]+)\"").matcher(body);
			return matcher.find() ? matcher.group(1) : "OK";
		}

		MockHttpServletRequestBuilder from(MockHttpServletRequestBuilder request, String ip) {
			return request.with(r -> { r.setRemoteAddr(ip); return r; });
		}

		MockHttpServletRequestBuilder businessRequest(String loginId, String password) {
			return post("/api/v1/auth/login/business").contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"loginId":"%s","password":"%s","remember":true}""".formatted(loginId, password));
		}

		void failTimes(String loginId, int times) throws Exception {
			for (int i = 0; i < times; i++) {
				assertThat(code(loginRequest(loginId, WRONG, true))).isEqualTo("INVALID_CREDENTIALS");
			}
		}

		@Test
		@DisplayName("5번 틀리면 맞는 비밀번호도 429 LOCKED, 10분")
		void fiveFailuresLockEvenCorrectPassword() throws Exception {
			failTimes("tester1", 5);

			mvc.perform(loginRequest("tester1", PASSWORD, true)).andExpect(status().isTooManyRequests())
				.andExpect(jsonPath("$.code").value("LOCKED"));
			assertThat(redis.getExpire("login:lock:tester1")).isBetween(1L, 600L);
		}

		@Test
		@DisplayName("성공하면 실패 횟수를 지운다")
		void successResetsFailureCount() throws Exception {
			failTimes("tester1", 4);
			loginOk();
			failTimes("tester1", 4);
			loginOk();
		}

		@Test
		@DisplayName("없는 아이디도 똑같이 잠긴다")
		void unknownIdLocksToo() throws Exception {
			failTimes("nobody1", 5);

			assertThat(code(loginRequest("nobody1", WRONG, true))).isEqualTo("LOCKED");
		}

		@Test
		@DisplayName("대소문자를 바꾸거나 다른 탭으로 시도해도 같은 횟수")
		void caseAndTabShareCount() throws Exception {
			failTimes("TESTER1", 2);
			failTimes("tester1", 1);
			assertThat(code(businessRequest("Tester1", WRONG))).isEqualTo("INVALID_CREDENTIALS");
			assertThat(code(businessRequest("tester1", WRONG))).isEqualTo("INVALID_CREDENTIALS");

			assertThat(code(loginRequest("tester1", PASSWORD, true))).isEqualTo("LOCKED");
		}

		@Test
		@DisplayName("잠긴 동안의 시도는 잠금을 늘리지 않는다")
		void lockedAttemptDoesNotExtendLock() throws Exception {
			failTimes("tester1", 5);
			redis.expire("login:lock:tester1", java.time.Duration.ofSeconds(100));

			assertThat(code(loginRequest("tester1", WRONG, true))).isEqualTo("LOCKED");
			assertThat(redis.getExpire("login:lock:tester1")).isBetween(1L, 100L);
		}

		@Test
		@DisplayName("맞는 비밀번호를 동시에 보내도 계정이 잠기지 않는다")
		void concurrentCorrectPasswordsDoNotLock() throws Exception {
			var codes = concurrently(12, PASSWORD);

			assertThat(codes).contains("OK").isSubsetOf("OK", "RATE_LIMITED");
			assertThat(redis.hasKey("login:lock:tester1")).isFalse();
			loginOk();
		}

		@Test
		@DisplayName("동시에 30번 보내도 비밀번호 확인은 5번까지")
		void concurrentAttemptsCheckPasswordAtMostFiveTimes() throws Exception {
			var codes = concurrently(30, WRONG);

			assertThat(codes).isSubsetOf("INVALID_CREDENTIALS", "LOCKED", "RATE_LIMITED");
			assertThat(codes.stream().filter("INVALID_CREDENTIALS"::equals).count()).isLessThanOrEqualTo(5);
		}

		/** 서로 다른 IP 로 tester1 에 동시에 보낸 응답 코드 */
		java.util.List<String> concurrently(int requests, String password) throws Exception {
			var pool = java.util.concurrent.Executors.newFixedThreadPool(requests);
			try {
				var start = new java.util.concurrent.CountDownLatch(1);
				var results = new java.util.ArrayList<java.util.concurrent.Future<String>>();
				for (int i = 0; i < requests; i++) {
					String ip = "10.9.0." + i;
					results.add(pool.submit(() -> {
						start.await();
						return code(from(loginRequest("tester1", password, true), ip));
					}));
				}
				start.countDown();
				var codes = new java.util.ArrayList<String>();
				for (var result : results) {
					codes.add(result.get(60, java.util.concurrent.TimeUnit.SECONDS));
				}
				return codes;
			}
			finally {
				pool.shutdownNow();
			}
		}

		@Test
		@DisplayName("같은 IP 는 1분에 20번, 21번째는 429. 계정 횟수는 안 오르고 refresh 는 안 막는다")
		void twentyFirstRequestFromIpIsRateLimited() throws Exception {
			for (int i = 0; i < 20; i++) {
				assertThat(code(from(loginRequest("nobody" + i, WRONG, true), "10.1.1.1"))).isEqualTo("INVALID_CREDENTIALS");
			}

			mvc.perform(from(loginRequest("tester1", PASSWORD, true), "10.1.1.1")).andExpect(status().isTooManyRequests())
				.andExpect(jsonPath("$.code").value("RATE_LIMITED"));
			assertThat(redis.hasKey("login:fail:user:tester1")).isFalse();
			assertThat(redis.getExpire("login:ip:10.1.1.1")).isBetween(1L, 60L);
			assertThat(code(from(loginRequest("tester1", WRONG, true), "10.1.1.2"))).isEqualTo("INVALID_CREDENTIALS");
			mvc.perform(from(post("/api/v1/auth/refresh"), "10.1.1.1")).andExpect(status().isUnauthorized());
		}

		@Test
		@DisplayName("잠금 로그는 WARN 이고 아이디를 남기지 않는다")
		void lockLogHasNoLoginId(CapturedOutput output) throws Exception {
			failTimes("tester1", 5);

			assertThat(output).contains("WARN").contains("로그인 잠금");
			assertThat(output.getOut()).doesNotContain("tester1");
		}

	}

	@Nested
	@DisplayName("access 블랙리스트")
	class Blacklist {

		void me(String access, int expected) throws Exception {
			mvc.perform(get("/api/v1/users/me").cookie(new Cookie("access_token", access))).andExpect(status().is(expected));
		}

		MvcResult refreshOk(String refresh) throws Exception {
			return mvc.perform(post("/api/v1/auth/refresh").cookie(new Cookie("refresh_token", refresh))).andExpect(status().isOk()).andReturn();
		}

		void logout(String refresh) throws Exception {
			mvc.perform(post("/api/v1/auth/logout").cookie(new Cookie("refresh_token", refresh))).andExpect(status().isNoContent());
		}

		@Test
		@DisplayName("로그아웃하면 그 access 토큰은 바로 401, 키는 16분")
		void logoutRevokesAccessToken() throws Exception {
			MvcResult login = loginOk();
			me(cookieValue(login, "access_token"), 200);

			logout(cookieValue(login, "refresh_token"));

			me(cookieValue(login, "access_token"), 401);
			var keys = redis.keys("blacklist:sid:*");
			assertThat(keys).hasSize(1);
			assertThat(redis.getExpire(keys.iterator().next())).isBetween(901L, 960L);
		}

		@Test
		@DisplayName("한 기기를 로그아웃해도 다른 기기는 그대로")
		void logoutKeepsOtherDevice() throws Exception {
			MvcResult deviceA = loginOk();
			MvcResult deviceB = loginOk();

			logout(cookieValue(deviceA, "refresh_token"));

			me(cookieValue(deviceB, "access_token"), 200);
		}

		@Test
		@DisplayName("모든 기기 로그아웃은 모든 access 토큰을 막는다 (:prev 키가 있어도)")
		void logoutAllRevokesEveryDevice() throws Exception {
			MvcResult deviceA = loginOk();
			MvcResult deviceB = loginOk();
			refreshOk(cookieValue(deviceB, "refresh_token"));

			mvc.perform(post("/api/v1/auth/logout-all").cookie(new Cookie("access_token", cookieValue(deviceA, "access_token"))))
				.andExpect(status().isNoContent());

			me(cookieValue(deviceA, "access_token"), 401);
			me(cookieValue(deviceB, "access_token"), 401);
		}

		@Test
		@DisplayName("refresh 재사용을 감지하면 access 토큰도 막는다")
		void reuseDetectionRevokesAccessTokens() throws Exception {
			String first = cookieValue(loginOk(), "refresh_token");
			String access = cookieValue(refreshOk(first), "access_token");
			redis.delete(redis.keys("session:*:prev"));

			mvc.perform(post("/api/v1/auth/refresh").cookie(new Cookie("refresh_token", first))).andExpect(status().isUnauthorized());

			me(access, 401);
		}

		@Test
		@DisplayName("회전 뒤 로그아웃하면 회전 전에 받은 access 토큰도 막힌다")
		void logoutAfterRotationRevokesOldAccess() throws Exception {
			MvcResult login = loginOk();
			MvcResult rotated = refreshOk(cookieValue(login, "refresh_token"));

			logout(cookieValue(rotated, "refresh_token"));

			me(cookieValue(login, "access_token"), 401);
			me(cookieValue(rotated, "access_token"), 401);
		}

		@Test
		@DisplayName("비밀값이 틀린 refresh 로 로그아웃해도 남의 세션은 막히지 않는다")
		void forgedRefreshSecretDoesNotBlacklist() throws Exception {
			MvcResult login = loginOk();
			String[] parts = cookieValue(login, "refresh_token").split("[.]", 3);

			logout(parts[0] + "." + parts[1] + ".forged-secret");

			me(cookieValue(login, "access_token"), 200);
			assertThat(redis.keys("blacklist:sid:*")).isEmpty();
		}

		@Test
		@DisplayName("sid 가 없는 토큰(배포 전 발급)은 통과, sid 형식이 틀리면 401")
		void tokenWithoutSidStillWorks() throws Exception {
			var key = new SecretKeySpec(jwtSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
			Instant now = Instant.now();
			var encoder = new NimbusJwtEncoder(new ImmutableSecret<>(key));
			var header = JwsHeader.with(MacAlgorithm.HS256).build();
			var base = JwtClaimsSet.builder().subject(personal.getLoginId().toString()).issuedAt(now).expiresAt(now.plusSeconds(600));

			me(encoder.encode(JwtEncoderParameters.from(header, base.build())).getTokenValue(), 200);
			me(encoder.encode(JwtEncoderParameters.from(header, base.claim("sid", "not-a-uuid").build())).getTokenValue(), 401);
		}

	}

	@Test
	@DisplayName("모르는 경로: 로그인 전엔 401(경로 존재를 안 알려줌), 로그인 후엔 404 JSON")
	void unknownPath() throws Exception {
		mvc.perform(get("/api/v1/nothing")).andExpect(status().isUnauthorized());
		mvc.perform(get("/api/v1/nothing").cookie(new Cookie("access_token", cookieValue(loginOk(), "access_token"))))
			.andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
	}

	@Test
	@DisplayName("잘못된 메서드·본문도 500 이 아니라 우리 형식의 405·400")
	void mvcErrorsAreJson() throws Exception {
		mvc.perform(get("/api/v1/auth/login")).andExpect(status().isMethodNotAllowed())
			.andExpect(jsonPath("$.ok").value(false)).andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"));
		mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content("{not json"))
			.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("BAD_REQUEST"));
	}


}
