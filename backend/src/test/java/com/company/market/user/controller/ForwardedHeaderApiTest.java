package com.company.market.user.controller;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Objects;

import com.company.market.TestInfraConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

/** X-Forwarded-For 처리는 Tomcat 이 한다 — MockMvc 로는 볼 수 없어 실제 서버를 띄운다 */
@Import(TestInfraConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class ForwardedHeaderApiTest {

	@LocalServerPort
	int port;

	@Autowired
	StringRedisTemplate redis;

	@AfterEach
	void tearDown() {
		Objects.requireNonNull(redis.getConnectionFactory()).getConnection().serverCommands().flushDb();
	}

	@Test
	@DisplayName("기본 설정은 X-Forwarded-For 를 믿지 않는다 — 헤더로 IP 제한을 피할 수 없다")
	void forgedForwardedForIsIgnored() throws Exception {
		var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1/auth/login"))
			.header("Content-Type", "application/json")
			.header("X-Forwarded-For", "203.0.113.7")
			.POST(HttpRequest.BodyPublishers.ofString("{\"loginId\":\"nobody1\",\"password\":\"wrong-wrong-1!\",\"remember\":false}"))
			.build();

		var response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());

		assertThat(response.statusCode()).isEqualTo(401);
		assertThat(redis.keys("login:ip:*")).containsExactly("login:ip:127.0.0.1");
	}

}
