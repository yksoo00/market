package com.company.market.user.service;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

import com.company.market.user.domain.User;
import com.company.market.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 사용자의 공개용 식별자(uid) ↔ 로그인 아이디 (계획 2026-12-02-public-user-id). 서버 안의 사용자 키는 로그인 아이디지만
 * 주소·API 요청·응답에는 로그인 아이디(인증 수단의 절반)를 내지 않고 uid 를 쓴다. 변환은 경계에서만, 이 클래스 한 곳에서 한다.
 * uid 는 추측할 수 있는 형식이라 접근 제어는 되지 않는다 — 모든 API 가 인증 정보와 소유자를 따로 비교한다.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class UserPublicIds {

	/** uid 형식: 두 글자 접두사 + 숫자 9자리 (UP261008001). 이 모양이 아니면 DB 를 읽지 않는다 */
	private static final Pattern PUBLIC_ID = Pattern.compile("^[A-Z]{2}\\d{9}$");

	private final UserRepository users;

	/** 로그인 아이디의 uid. 사용자가 없으면 null */
	public String publicIdOf(String loginId) {
		if (loginId == null) {
			return null;
		}
		return users.findByLoginId(loginId).map(User::getId).orElse(null);
	}

	/** 여러 로그인 아이디의 uid 를 한 번에 (목록 N+1 방지). 사용자가 없는 건 빠진다 */
	public Map<String, String> publicIdsOf(Collection<String> loginIds) {
		Map<String, String> map = new HashMap<>();
		if (loginIds == null || loginIds.isEmpty()) {
			return map;
		}
		for (User user : users.findAllByLoginIdIn(loginIds)) {
			map.put(user.getLoginId(), user.getId());
		}
		return map;
	}

	/**
	 * uid 의 로그인 아이디. 형식이 아니거나 없으면 empty — 로그인 아이디를 넣어 봐도 없는 uid 와 같은 결과라
	 * 아이디가 존재하는지 알 수 없다
	 */
	public Optional<String> loginIdOf(String publicId) {
		if (publicId == null || !PUBLIC_ID.matcher(publicId).matches()) {
			return Optional.empty();
		}
		return users.findById(publicId).map(User::getLoginId);
	}

}
