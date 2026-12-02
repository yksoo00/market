package com.company.market.user.service;

import java.util.Optional;

import com.company.market.common.auth.JwtProvider;
import com.company.market.common.auth.LoginAttemptGuard;
import com.company.market.common.auth.RefreshSessionStore;
import com.company.market.common.exception.ApiException;
import com.company.market.common.exception.ErrorCode;
import com.company.market.user.domain.User;
import com.company.market.user.domain.UserKind;
import com.company.market.user.dto.LoginResult;
import com.company.market.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

/**
 * 로그인 메서드에 @Transactional 을 걸지 않는 이유: bcrypt(cost 12, ~250ms)와 Redis 호출 동안 DB 커넥션을 붙잡고 있으면
 * 로그인이 몰릴 때 풀이 말라 다른 API 까지 멈춘다. 조회는 리포지토리 호출 하나, 갱신은 save 하나로 각자 짧게 끝낸다.
 */
@Service
@RequiredArgsConstructor
public class AuthService {

	/** 보안 이벤트. userId·IP 만 — 아이디·이메일은 로그 금지 (security.md "로그·감사") */
	private static final Logger log = LoggerFactory.getLogger(AuthService.class);

	/**
	 * 없는 아이디도 bcrypt 를 한 번 돌려 응답 시간을 맞춘다. 안 그러면 "아이디 있음/없음"이 시간으로 구분됨.
	 * 아무 비밀번호와도 일치하지 않는 임의의 해시.
	 */
	private static final String DUMMY_HASH = "$2a$12$C6UzMDM.H6dfI/f/IKcEeO5nMv2Fh3zM8ZzAKzYQzd0xh3G2j1Gce";

	private final UserRepository users;

	private final PasswordEncoder passwordEncoder;

	private final JwtProvider jwt;

	private final RefreshSessionStore sessions;

	private final LoginAttemptGuard attempts;

	public LoginResult login(String loginId, String password, boolean remember, String ip) {
		attempts.acquire(loginId, ip);
		return authenticate(loginId, UserKind.PERSONAL, password, remember, ip);
	}

	/**
	 * 기업: 아이디·비밀번호 (2026-10-13, 사업자번호 로그인에서 바꿈). 개인 탭과 계정이 섞이지 않게 종류로 거른다.
	 * 사업자번호 로그인 시절에 가입한 계정은 user_id 가 사업자번호라 그 번호를 아이디로 넣으면 된다.
	 */
	public LoginResult loginBusiness(String loginId, String password, boolean remember, String ip) {
		attempts.acquire(loginId, ip);
		return authenticate(loginId, UserKind.BUSINESS, password, remember, ip);
	}

	private LoginResult authenticate(String loginId, UserKind kind, String password, boolean remember, String ip) {
		Optional<User> found;
		boolean matches;
		try {
			found = users.findByLoginId(loginId).filter(u -> u.getKind() == kind);
			String hash = found.map(User::getPasswordHash).orElse(DUMMY_HASH);
			// 소셜 전용 계정은 password_hash 가 null → 아이디/비번 로그인 불가
			matches = hash != null && passwordEncoder.matches(password, hash);
		}
		catch (RuntimeException e) {
			attempts.release(loginId);
			throw e;
		}
		if (found.isEmpty() || !matches) {
			// 계정을 식별하는 값은 남기지 않는다 — 사용자 값이 로그인 아이디가 되어(2026-12-02) 남기면 입력한 아이디(비밀번호를 잘못 넣은 경우 포함)가 로그에 남는다
			log.info("로그인 실패 ip={}", ip);
			attempts.recordFailure(loginId, ip);
			throw new ApiException(ErrorCode.INVALID_CREDENTIALS);
		}
		attempts.recordSuccess(loginId);
		User user = found.get();
		user.recordLogin();
		users.save(user);
		// 사용자를 가리키는 값은 로그인 아이디다 (2026-12-02, 전엔 uid)
		log.info("로그인 userId={} ip={}", user.getLoginId(), ip);
		RefreshSessionStore.Issued session = sessions.issue(user.getLoginId(), remember);
		return new LoginResult(user.getLoginId(), jwt.createAccessToken(user.getLoginId(), session.deviceId()), session.token(), remember);
	}

	/** refresh 회전. 실패 이유(만료·로그아웃·재사용 감지)는 구분해서 알려주지 않는다 */
	public LoginResult refresh(String refreshToken) {
		RefreshSessionStore.Rotated rotated = sessions.rotate(refreshToken)
			.orElseThrow(() -> new ApiException(ErrorCode.SESSION_EXPIRED));
		User user = users.findByLoginId(rotated.userId()).orElseThrow(() -> {
			sessions.revokeAll(rotated.userId());
			return new ApiException(ErrorCode.SESSION_EXPIRED);
		});
		return new LoginResult(user.getLoginId(), jwt.createAccessToken(user.getLoginId(), rotated.deviceId()), rotated.token(), rotated.remember());
	}

	public void logout(String refreshToken) {
		sessions.revoke(refreshToken);
	}

	public void logoutAll(String userId) {
		sessions.revokeAll(userId);
	}

}
