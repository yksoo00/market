package com.company.market.common.auth;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import com.company.market.common.exception.ApiException;
import com.company.market.common.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * 개인정보 화면 비밀번호 재확인 (security.md "인증"). 통과 표시는 로그인 세션(sid) 단위로 10분 —
 * 다른 기기에서 재확인한 것으로는 열리지 않는다. 세션을 끊으면 그 sid 의 access 토큰은 블랙리스트로 거절되므로 표시를 따로 지우지 않는다.
 * 실패 제한은 로그인과 같은 수치·같은 Lua(확인 중/실패 분리)지만 키를 따로 써서 서로를 잠그지 않는다.
 */
@Component
@RequiredArgsConstructor
public class ReauthGuard {

	private static final Logger log = LoggerFactory.getLogger(ReauthGuard.class);

	private static final Duration PASSED_TTL = Duration.ofMinutes(10);

	private static final int ACCOUNT_LIMIT = 5;

	private static final Duration FAILURE_WINDOW = Duration.ofMinutes(10);

	private static final Duration LOCK = Duration.ofMinutes(10);

	private static final Duration PENDING_TTL = Duration.ofMinutes(1);

	private static final long ALLOWED = 0;

	private static final long LOCKED = 1;

	private final StringRedisTemplate redis;

	/** 통과 표시가 없으면 403 REAUTH_REQUIRED. sid 가 없는 옛 토큰도 같다 */
	public void require(UUID sessionId) {
		if (sessionId == null || !Boolean.TRUE.equals(redis.hasKey(passedKey(sessionId)))) {
			throw new ApiException(ErrorCode.REAUTH_REQUIRED);
		}
	}

	/** 비밀번호 확인 전에 부른다. 통과하면 pass·recordFailure·release 중 하나를 꼭 부른다 */
	public void acquire(String userId, UUID sessionId) {
		if (sessionId == null) {
			throw new ApiException(ErrorCode.REAUTH_REQUIRED);
		}
		Long result = redis.execute(LoginAttemptGuard.ACQUIRE, keys(userId), String.valueOf(ACCOUNT_LIMIT),
				String.valueOf(PENDING_TTL.toSeconds()));
		if (result == null || result != ALLOWED) {
			throw new ApiException(result != null && result == LOCKED ? ErrorCode.REAUTH_LOCKED : ErrorCode.RATE_LIMITED);
		}
	}

	public void recordFailure(String userId, String ip) {
		Long locked = redis.execute(LoginAttemptGuard.FAIL, keys(userId), String.valueOf(ACCOUNT_LIMIT),
				String.valueOf(FAILURE_WINDOW.toSeconds()), String.valueOf(LOCK.toSeconds()));
		if (locked != null && locked == 1) {
			log.warn("비밀번호 재확인 잠금(계정 {}회 실패) userId={} ip={}", ACCOUNT_LIMIT, userId, ip);
		}
	}

	public void pass(String userId, UUID sessionId) {
		release(userId);
		redis.delete(failureKey(userId));
		redis.opsForValue().set(passedKey(sessionId), "1", PASSED_TTL);
	}

	/** 맞고 틀림을 가리기 전에 끝난 시도(서버 오류) — 실패로 세지 않는다 */
	public void release(String userId) {
		redis.execute(LoginAttemptGuard.RELEASE, List.of(pendingKey(userId)));
	}

	private static List<String> keys(String userId) {
		return List.of("reauth:lock:" + userId, failureKey(userId), pendingKey(userId));
	}

	private static String failureKey(String userId) {
		return "reauth:fail:" + userId;
	}

	private static String pendingKey(String userId) {
		return "reauth:pending:" + userId;
	}

	private static String passedKey(UUID sessionId) {
		return "reauth:sid:" + sessionId;
	}

}
