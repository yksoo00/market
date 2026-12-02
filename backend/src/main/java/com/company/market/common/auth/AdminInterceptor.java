package com.company.market.common.auth;

import com.company.market.common.exception.ApiException;
import com.company.market.common.exception.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * /api/v1/admin/** 의 관문 (계획 2026-12-02-admin-base). 관리자가 아니면 403. 이 경로 아래에 두는 API 는 컨트롤러가 따로 검사하지 않아도
 * 이 검사가 자동으로 걸린다 — 검사를 빠뜨릴 수 없게 하려는 것이다. 비로그인은 SecurityConfig 가 먼저 401 로 막는다.
 * 사용자ID 는 인증 주체에서만 읽는다(요청 헤더·쿼리의 값은 보지 않는다)
 */
@RequiredArgsConstructor
public class AdminInterceptor implements HandlerInterceptor {

	private final AdminChecker adminChecker;

	@Override
	public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
		Authentication auth = SecurityContextHolder.getContext().getAuthentication();
		if (auth == null || !(auth.getPrincipal() instanceof AuthenticatedUser user) || !adminChecker.isAdmin(user.id())) {
			throw new ApiException(ErrorCode.FORBIDDEN);
		}
		return true;
	}

}
