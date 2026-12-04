package com.company.market.common.auth;

import java.io.IOException;
import java.util.List;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.slf4j.MDC;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** access 쿠키 → SecurityContext (+ MDC userId). 토큰이 없거나 틀리면 그냥 통과시키고, 인증 필요 여부는 SecurityConfig 가 판단 */
@Component
@RequiredArgsConstructor
public class JwtAuthenticationFilter extends OncePerRequestFilter {

	/** 인증된 요청의 로그인 세션 번호(access 토큰 sid, UUID). 개인정보 화면 재확인이 세션 단위라 컨트롤러가 @RequestAttribute 로 읽는다 */
	public static final String SESSION_ID_ATTR = "auth.sessionId";

	private final JwtProvider jwt;

	private final AuthCookies cookies;

	private final AccessBlacklist blacklist;

	@Override
	protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
			throws ServletException, IOException {
		cookies.read(req, AuthCookies.ACCESS).flatMap(jwt::parse)
			.filter(token -> token.sessionId() == null || !blacklist.isRevoked(token.sessionId()))
			.ifPresent(token -> {
			var user = token.user();
			var auth = new UsernamePasswordAuthenticationToken(user, null,
					List.of());
			SecurityContextHolder.getContext().setAuthentication(auth);
			MDC.put("userId", user.id().toString()); // RequestIdFilter 가 요청 끝에 MDC 를 비운다
			if (token.sessionId() != null) {
				req.setAttribute(SESSION_ID_ATTR, token.sessionId());
			}
		});
		chain.doFilter(req, res);
	}

}
