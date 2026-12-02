package com.company.market.user.service;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;

import com.company.market.user.domain.User;
import com.company.market.user.domain.UserKind;
import com.company.market.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 다른 도메인이 화면에 보여 줄 사용자 표시 이름만 (개인정보 없이). 도메인 간은 service 로만 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class UserDirectory {

	private final UserRepository users;

	/**
	 * 남에게 보여 줄 이름: 별명을 쓰는 개인은 별명, 기업은 회사명. 그 밖엔 값이 없다(null) —
	 * User.getNickname() 은 이때 로그인 아이디를 돌려주는데, 로그인 아이디는 자격증명 절반이라 남에게 보이지 않는다
	 * (스펙 2026-10-15 "상대방은 닉네임만"). 한 쿼리로 묶어 조회(목록 N+1 방지), 없는 id 는 빠진다.
	 */
	public Map<String, String> nicknamesOf(Collection<String> ids) {
		Map<String, String> names = new HashMap<>();
		for (User user : users.findAllByLoginIdIn(ids)) {
			names.put(user.getLoginId(), publicName(user));
		}
		return names;
	}

	/**
	 * 알림 메일 받을 주소 — 서버 안(메일 발송)에서만 쓴다. API 응답·로그에 넣지 않는다(개인정보).
	 * 비어 있는 사용자는 빠진다
	 */
	public Map<String, String> emailsOf(Collection<String> ids) {
		Map<String, String> emails = new HashMap<>();
		for (User user : users.findAllByLoginIdIn(ids)) {
			if (user.getEmail() != null && !user.getEmail().isBlank()) {
				emails.put(user.getLoginId(), user.getEmail());
			}
		}
		return emails;
	}

	/**
	 * 이 사용자의 로그인 아이디가 loginId 인가 — 아이디 값을 밖으로 내보내지 않고 비교 결과만 준다.
	 * 문의 게시판의 임시 관리자 판정에 쓴다 (decisions.md 2026-11-19)
	 */
	public boolean hasLoginId(String id, String loginId) {
		// 사용자를 가리키는 값이 곧 로그인 아이디다 (2026-12-02) — 값이 같고 그 계정이 있는지만 본다
		return loginId.equals(id) && users.existsByLoginId(id);
	}

	/**
	 * 이 사용자의 로그인 아이디가 목록 안에 있나 — 사용자를 한 번만 읽고 값은 밖으로 내보내지 않는다. 관리자 판정에 쓴다
	 * (목록 항목마다 hasLoginId 로 읽지 않게, 2026-12-02)
	 */
	public boolean hasAnyLoginId(String id, Collection<String> loginIds) {
		if (id == null || loginIds == null || loginIds.isEmpty()) {
			return false;
		}
		return loginIds.contains(id) && users.existsByLoginId(id);
	}

	private static String publicName(User user) {
		if (user.getKind() == UserKind.BUSINESS) {
			return user.getCompanyName() == null || user.getCompanyName().isBlank() ? null : user.getCompanyName();
		}
		return "Y".equals(user.getNicknameUsage()) ? user.getUserNickname() : null;
	}

}
