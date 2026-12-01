package com.company.market.common.auth;

import java.time.Duration;
import java.util.Locale;

import com.company.market.common.exception.ApiException;
import com.company.market.common.exception.ErrorCode;
import com.company.market.common.ratelimit.RateLimiter;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * 로그인 시도 제한 (security.md "인증"): 같은 계정은 10분 안에 5번 실패하면 10분 잠금, 같은 IP 는 1분에 20번.
 * 계정 키는 입력한 아이디의 소문자 — 없는 아이디도 똑같이 세어 존재 여부가 드러나지 않는다. 로그에는 IP 만 남긴다.
 */
@Component
@RequiredArgsConstructor
public class LoginAttemptGuard {

	private static final Logger log = LoggerFactory.getLogger(LoginAttemptGuard.class);

	private static final int ACCOUNT_LIMIT = 5;

	private static final Duration FAILURE_WINDOW = Duration.ofMinutes(10);

	private static final Duration LOCK = Duration.ofMinutes(10);

	private static final int IP_LIMIT = 20;

	private static final Duration IP_WINDOW = Duration.ofMinutes(1);

	private final StringRedisTemplate redis;

	private final RateLimiter limiter;

	/**
	 * 비밀번호 확인 전에 부른다. 횟수를 여기서 먼저 올린다 — 틀린 뒤에 올리면 동시에 보낸 요청이 모두 확인 단계를 지나간다.
	 * 성공하면 recordSuccess 가 지운다. IP 검사가 먼저라 IP 로 거절한 요청은 계정 횟수를 올리지 않는다.
	 */
	public void acquire(String loginId, String ip) {
		long fromIp = limiter.increment("login:ip:" + ip, IP_WINDOW);
		if (fromIp > IP_LIMIT) {
			if (fromIp == IP_LIMIT + 1) {
				log.warn("로그인 IP 제한 도달 ip={}", ip);
			}
			throw new ApiException(ErrorCode.RATE_LIMITED);
		}
		if (Boolean.TRUE.equals(redis.hasKey(lockKey(loginId)))) {
			throw new ApiException(ErrorCode.LOCKED);
		}
		if (limiter.increment(failureKey(loginId), FAILURE_WINDOW) > ACCOUNT_LIMIT) {
			lock(loginId, ip);
			throw new ApiException(ErrorCode.LOCKED);
		}
	}

	public void recordFailure(String loginId, String ip) {
		String count = redis.opsForValue().get(failureKey(loginId));
		if (count != null && Long.parseLong(count) >= ACCOUNT_LIMIT) {
			lock(loginId, ip);
			limiter.reset(failureKey(loginId));
		}
	}

	public void recordSuccess(String loginId) {
		limiter.reset(failureKey(loginId));
	}

	/** 이미 잠겨 있으면 시간을 늘리지 않는다 */
	private void lock(String loginId, String ip) {
		if (Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(lockKey(loginId), "1", LOCK))) {
			log.warn("로그인 잠금(계정 {}회 실패) ip={}", ACCOUNT_LIMIT, ip);
		}
	}

	private static String failureKey(String loginId) {
		return "login:fail:user:" + loginId.toLowerCase(Locale.ROOT);
	}

	private static String lockKey(String loginId) {
		return "login:lock:" + loginId.toLowerCase(Locale.ROOT);
	}

}
