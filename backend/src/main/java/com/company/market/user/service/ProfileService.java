package com.company.market.user.service;

import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import com.company.market.common.auth.ReauthGuard;
import com.company.market.common.exception.ApiException;
import com.company.market.common.exception.ErrorCode;
import com.company.market.common.exception.ValidationException;
import com.company.market.user.domain.User;
import com.company.market.user.domain.UserKind;
import com.company.market.user.dto.ChangeManagerRequest;
import com.company.market.user.dto.ProfileResponse;
import com.company.market.user.dto.UpdateBusinessProfileRequest;
import com.company.market.user.dto.UpdatePersonalProfileRequest;
import com.company.market.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 마이페이지 개인정보 수정 (설계 docs/superpowers/specs/2026-12-04-profile-edit-design.md).
 * 조회·수정은 모두 비밀번호 재확인(세션 단위 10분)을 통과해야 한다 — 확인은 컨트롤러가 ReauthGuard.require 로.
 */
@Service
@RequiredArgsConstructor
public class ProfileService {

	private static final Logger log = LoggerFactory.getLogger(ProfileService.class);

	private final UserRepository users;

	private final PasswordEncoder passwordEncoder;

	private final ReauthGuard reauth;

	private final IdentityVerifier identityVerifier;

	/** 별명 유일 제약 위반을 409 로 바꾸려면 커밋까지 이 메서드 안에서 끝나야 해서 템플릿으로 감싼다 */
	private final TransactionTemplate tx;

	public void reauth(String userId, UUID sessionId, String password, String ip) {
		reauth.acquire(userId, sessionId);
		boolean matches;
		try {
			String hash = users.findByLoginId(userId).map(User::getPasswordHash).orElse(null);
			matches = hash != null && passwordEncoder.matches(password, hash);
		}
		catch (RuntimeException e) {
			reauth.release(userId);
			throw e;
		}
		if (!matches) {
			log.info("비밀번호 재확인 실패 userId={} ip={}", userId, ip);
			reauth.recordFailure(userId, ip);
			throw new ApiException(ErrorCode.REAUTH_PASSWORD_MISMATCH, ErrorCode.REAUTH_PASSWORD_MISMATCH.message(),
					Map.of("password", ErrorCode.REAUTH_PASSWORD_MISMATCH.message()));
		}
		reauth.pass(userId, sessionId);
	}

	public ProfileResponse get(String userId) {
		return ProfileResponse.from(find(userId));
	}

	public ProfileResponse updatePersonal(String userId, UpdatePersonalProfileRequest req) {
		boolean useNickname = "Y".equals(req.nicknameUsage());
		if (useNickname && (req.nickname() == null || req.nickname().isBlank())) {
			throw new ValidationException(Map.of("nickname", "별명을 입력하세요."));
		}
		return save(userId, UserKind.PERSONAL, user -> {
			if (useNickname && users.existsByNicknameAndKindAndIdNot(req.nickname(), UserKind.PERSONAL, user.getId())) {
				throw new ApiException(ErrorCode.DUPLICATE_NICKNAME);
			}
			// 사용 안 함이면 보낸 별명은 버리고 저장된 값을 둔다. 중복 검사를 안 거친 값이 저장되면
			// 그 별명의 원래 주인이 저장할 때마다 409 가 난다
			String nickname = useNickname ? req.nickname() : user.getUserNickname();
			user.updatePersonalProfile(normalize(req.email()), nickname, req.nicknameUsage(), req.address(), req.contactMethod());
		});
	}

	public ProfileResponse updateBusiness(String userId, UpdateBusinessProfileRequest req) {
		return save(userId, UserKind.BUSINESS,
				user -> user.updateBusinessProfile(normalize(req.email()), req.contactMethod(), req.companyTel(), req.companyAddress()));
	}

	public ProfileResponse changeManager(String userId, ChangeManagerRequest req) {
		if (find(userId).getKind() != UserKind.BUSINESS) {
			throw new ApiException(ErrorCode.FORBIDDEN);
		}
		IdentityVerifier.VerifiedIdentity verified = identityVerifier.resolve(req.verificationToken(), req.name(), req.phone())
			.orElseThrow(() -> new ApiException(ErrorCode.VERIFICATION_EXPIRED));
		ProfileResponse changed = save(userId, UserKind.BUSINESS,
				user -> user.changeManager(verified.name(), verified.phone(), normalize(req.email())));
		log.info("기업 담당자 변경 userId={}", userId);
		return changed;
	}

	/** 가입(SignupService)과 같은 모양으로 저장한다 */
	private static String normalize(String email) {
		return email.trim().toLowerCase(Locale.ROOT);
	}

	private ProfileResponse save(String userId, UserKind kind, Consumer<User> change) {
		try {
			return tx.execute(status -> {
				User user = find(userId);
				if (user.getKind() != kind) {
					throw new ApiException(ErrorCode.FORBIDDEN);
				}
				change.accept(user);
				users.saveAndFlush(user);
				return ProfileResponse.from(user);
			});
		}
		catch (DataIntegrityViolationException e) {
			// 미리 확인해도 동시에 같은 별명으로 바꾸는 경쟁은 DB 유일 제약만 잡는다
			if (String.valueOf(e.getMostSpecificCause().getMessage()).contains("ux_trd_user_info_nickname")) {
				throw new ApiException(ErrorCode.DUPLICATE_NICKNAME);
			}
			throw e;
		}
	}

	private User find(String userId) {
		return users.findByLoginId(userId).orElseThrow(() -> new ApiException(ErrorCode.SESSION_EXPIRED));
	}

}
