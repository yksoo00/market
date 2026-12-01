package com.company.market.common.auth;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

import com.company.market.TestInfraConfiguration;
import com.company.market.common.config.AppProperties;
import com.company.market.common.crypto.PiiHasher;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 요청 사이에 끼어드는 상황을 순서를 정해 만든다 */
@Import(TestInfraConfiguration.class)
@SpringBootTest
@ActiveProfiles("test")
class LoginDefenseRaceTest {

	@Autowired
	StringRedisTemplate redis;

	@Autowired
	AppProperties props;

	@Autowired
	AccessBlacklist blacklist;

	@Autowired
	LoginAttemptGuard guard;

	@AfterEach
	void tearDown() {
		Objects.requireNonNull(redis.getConnectionFactory()).getConnection().serverCommands().flushDb();
	}

	@Test
	@DisplayName("회전하는 사이에 모든 세션을 끊으면 세션이 되살아나지 않는다")
	void rotationDoesNotReviveRevokedSession() {
		PiiHasher hasher = mock(PiiHasher.class);
		RefreshSessionStore sessions = new RefreshSessionStore(redis, hasher, props, blacklist);
		AtomicBoolean interrupt = new AtomicBoolean();
		when(hasher.hash(anyString())).thenAnswer(call -> {
			if (interrupt.getAndSet(false)) {
				sessions.revokeAll("UT000000001");
			}
			return "same";
		});
		String token = sessions.issue("UT000000001", true).token();
		// rotate 는 저장된 값을 읽은 뒤 해시를 만든다 — 그 순간 logout-all 이 끼어든다
		interrupt.set(true);

		assertThat(sessions.rotate(token)).isEmpty();
		assertThat(redis.keys("session:UT000000001:*")).noneMatch(key -> !key.endsWith(":prev"));
	}

	@Test
	@DisplayName("결과 없이 끝난 시도(서버 오류)는 실패 횟수에 남지 않는다")
	void releasedAttemptsDoNotCount() {
		for (int i = 0; i < 8; i++) {
			guard.acquire("tester9", "10.8.0." + i);
			guard.release("tester9");
		}

		guard.acquire("tester9", "10.8.0.99");
		assertThat(redis.hasKey("login:lock:tester9")).isFalse();
	}

}
