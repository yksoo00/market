package com.company.market.common.auth;

import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AccessBlacklistTest {

	@Test
	@DisplayName("Redis 를 읽지 못하면 막힌 것으로 본다")
	void redisFailureCountsAsRevoked() {
		StringRedisTemplate redis = mock(StringRedisTemplate.class);
		when(redis.hasKey(anyString())).thenThrow(new RedisConnectionFailureException("down"));

		assertThat(new AccessBlacklist(redis, mock(JwtProvider.class)).isRevoked(UUID.randomUUID())).isTrue();
	}

}
