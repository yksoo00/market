package com.company.market.common.auth;

import java.time.Duration;
import java.util.UUID;

import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * 끊은 로그인 세션(기기)의 access 토큰 거절 목록. Redis `blacklist:sid:{deviceId}` (security.md "인증").
 * 토큰이 아니라 세션 단위라 같은 세션에서 회전하며 발급한 토큰이 한 번에 막힌다.
 */
@Component
@RequiredArgsConstructor
public class AccessBlacklist {

	private static final Logger log = LoggerFactory.getLogger(AccessBlacklist.class);

	private static final String KEY_PREFIX = "blacklist:sid:";

	/** 검증기(NimbusJwtDecoder)는 만료 뒤 60초까지 받는다. access 수명만큼만 두면 끊은 토큰이 마지막 60초에 다시 통한다 */
	private static final Duration CLOCK_SKEW = Duration.ofMinutes(1);

	private final StringRedisTemplate redis;

	private final JwtProvider jwt;

	public void revoke(UUID sessionId) {
		redis.opsForValue().set(KEY_PREFIX + sessionId, "1", jwt.accessTtl().plus(CLOCK_SKEW));
	}

	/** 읽지 못하면 막힌 것으로 본다 — 끊은 토큰을 통과시키지 않기 위해 */
	public boolean isRevoked(UUID sessionId) {
		try {
			return Boolean.TRUE.equals(redis.hasKey(KEY_PREFIX + sessionId));
		}
		catch (RuntimeException e) {
			log.warn("access 블랙리스트 확인 실패 — 인증하지 않음 ({})", e.getClass().getSimpleName());
			return true;
		}
	}

}
