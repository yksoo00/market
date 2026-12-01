package com.company.market.common.auth;

import java.time.Duration;
import java.util.List;
import java.util.Locale;

import com.company.market.common.exception.ApiException;
import com.company.market.common.exception.ErrorCode;
import com.company.market.common.ratelimit.RateLimiter;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

/**
 * 로그인 시도 제한 (security.md "인증"): 같은 계정은 10분 안에 5번 실패하면 10분 잠금, 같은 IP 는 1분에 20번.
 * 계정 키는 입력한 아이디의 소문자 — 없는 아이디도 똑같이 세어 존재 여부가 드러나지 않는다. 로그에는 IP 만 남긴다.
 * "확인 중인 시도"와 "실패"를 따로 센다. 둘의 합이 5를 넘지 않게 해 동시 요청도 5번까지만 비밀번호를 확인하고,
 * 잠금은 실패로만 만든다 — 맞는 비밀번호를 동시에 보낸 것으로 잠기면 안 된다.
 * 검사와 증감은 Lua 하나씩이다. 나누면 그 사이에 잠금이 생겨도 통과한다.
 */
@Component
@RequiredArgsConstructor
public class LoginAttemptGuard {

	private static final Logger log = LoggerFactory.getLogger(LoginAttemptGuard.class);

	private static final int ACCOUNT_LIMIT = 5;

	private static final Duration FAILURE_WINDOW = Duration.ofMinutes(10);

	private static final Duration LOCK = Duration.ofMinutes(10);

	/** 서버가 시도 도중 죽어도 "확인 중" 수가 남지 않게 */
	private static final Duration PENDING_TTL = Duration.ofMinutes(1);

	private static final int IP_LIMIT = 20;

	private static final Duration IP_WINDOW = Duration.ofMinutes(1);

	private static final long ALLOWED = 0;

	private static final long LOCKED = 1;

	/** KEYS: 잠금, 실패, 확인 중. 반환 0 통과, 1 잠김, 2 남은 자리를 다른 시도가 쓰는 중 */
	private static final RedisScript<Long> ACQUIRE = new DefaultRedisScript<>("""
			if redis.call('EXISTS', KEYS[1]) == 1 then return 1 end
			local failed = tonumber(redis.call('GET', KEYS[2]) or '0')
			local pending = tonumber(redis.call('GET', KEYS[3]) or '0')
			if failed + pending >= tonumber(ARGV[1]) then return 2 end
			if redis.call('INCR', KEYS[3]) == 1 then redis.call('EXPIRE', KEYS[3], ARGV[2]) end
			return 0
			""", Long.class);

	/** KEYS: 잠금, 실패, 확인 중. 이번 실패로 새로 잠갔으면 1 */
	private static final RedisScript<Long> FAIL = new DefaultRedisScript<>("""
			if tonumber(redis.call('GET', KEYS[3]) or '0') > 0 then redis.call('DECR', KEYS[3]) end
			local failed = redis.call('INCR', KEYS[2])
			if failed == 1 then redis.call('EXPIRE', KEYS[2], ARGV[2]) end
			if failed < tonumber(ARGV[1]) then return 0 end
			redis.call('DEL', KEYS[2])
			if redis.call('SET', KEYS[1], '1', 'EX', ARGV[3], 'NX') then return 1 end
			return 0
			""", Long.class);

	private static final RedisScript<Long> RELEASE = new DefaultRedisScript<>("""
			if tonumber(redis.call('GET', KEYS[1]) or '0') > 0 then return redis.call('DECR', KEYS[1]) end
			return 0
			""", Long.class);

	private final StringRedisTemplate redis;

	private final RateLimiter limiter;

	/**
	 * 비밀번호 확인 전에 부른다. 통과하면 recordSuccess·recordFailure·release 중 하나를 꼭 부른다.
	 * IP 검사가 먼저라 IP 로 거절한 요청은 계정 횟수를 건드리지 않는다.
	 */
	public void acquire(String loginId, String ip) {
		long fromIp = limiter.increment("login:ip:" + ip, IP_WINDOW);
		if (fromIp > IP_LIMIT) {
			if (fromIp == IP_LIMIT + 1) {
				log.warn("로그인 IP 제한 도달 ip={}", ip);
			}
			throw new ApiException(ErrorCode.RATE_LIMITED);
		}
		Long result = redis.execute(ACQUIRE, keys(loginId), String.valueOf(ACCOUNT_LIMIT), String.valueOf(PENDING_TTL.toSeconds()));
		if (result == null || result != ALLOWED) {
			throw new ApiException(result != null && result == LOCKED ? ErrorCode.LOCKED : ErrorCode.RATE_LIMITED);
		}
	}

	public void recordFailure(String loginId, String ip) {
		Long locked = redis.execute(FAIL, keys(loginId), String.valueOf(ACCOUNT_LIMIT),
				String.valueOf(FAILURE_WINDOW.toSeconds()), String.valueOf(LOCK.toSeconds()));
		if (locked != null && locked == 1) {
			log.warn("로그인 잠금(계정 {}회 실패) ip={}", ACCOUNT_LIMIT, ip);
		}
	}

	public void recordSuccess(String loginId) {
		release(loginId);
		limiter.reset(failureKey(loginId));
	}

	/** 맞고 틀림을 가리기 전에 끝난 시도(서버 오류) — 실패로 세지 않는다 */
	public void release(String loginId) {
		redis.execute(RELEASE, List.of(pendingKey(loginId)));
	}

	private static List<String> keys(String loginId) {
		return List.of("login:lock:" + normalize(loginId), failureKey(loginId), pendingKey(loginId));
	}

	private static String failureKey(String loginId) {
		return "login:fail:user:" + normalize(loginId);
	}

	private static String pendingKey(String loginId) {
		return "login:pending:" + normalize(loginId);
	}

	private static String normalize(String loginId) {
		return loginId.toLowerCase(Locale.ROOT);
	}

}
