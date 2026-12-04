package com.company.market.user.controller;

import java.util.UUID;

import com.company.market.common.api.ApiResponse;
import com.company.market.common.auth.AuthenticatedUser;
import com.company.market.common.auth.JwtAuthenticationFilter;
import com.company.market.common.auth.ReauthGuard;
import com.company.market.user.dto.ChangeManagerRequest;
import com.company.market.user.dto.ProfileResponse;
import com.company.market.user.dto.ReauthRequest;
import com.company.market.user.dto.UpdateBusinessProfileRequest;
import com.company.market.user.dto.UpdatePersonalProfileRequest;
import com.company.market.user.service.ProfileService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 마이페이지 개인정보 수정. 사용자는 인증 정보에서만, 세션 번호(sid)는 JwtAuthenticationFilter 가 넣은 요청 속성에서 */
@RestController
@RequestMapping("/api/v1/users/me")
@RequiredArgsConstructor
public class ProfileController {

	private final ProfileService profiles;

	private final ReauthGuard reauth;

	@PostMapping("/reauth")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void reauth(@AuthenticationPrincipal AuthenticatedUser me,
			@RequestAttribute(name = JwtAuthenticationFilter.SESSION_ID_ATTR, required = false) UUID sid,
			@Valid @RequestBody ReauthRequest body, HttpServletRequest req) {
		profiles.reauth(me.id(), sid, body.password(), req.getRemoteAddr());
	}

	@GetMapping("/profile")
	public ApiResponse<ProfileResponse> get(@AuthenticationPrincipal AuthenticatedUser me,
			@RequestAttribute(name = JwtAuthenticationFilter.SESSION_ID_ATTR, required = false) UUID sid) {
		reauth.require(sid);
		return ApiResponse.of(profiles.get(me.id()));
	}

	@PatchMapping("/profile/personal")
	public ApiResponse<ProfileResponse> updatePersonal(@AuthenticationPrincipal AuthenticatedUser me,
			@RequestAttribute(name = JwtAuthenticationFilter.SESSION_ID_ATTR, required = false) UUID sid,
			@Valid @RequestBody UpdatePersonalProfileRequest body) {
		reauth.require(sid);
		return ApiResponse.of(profiles.updatePersonal(me.id(), body));
	}

	@PatchMapping("/profile/business")
	public ApiResponse<ProfileResponse> updateBusiness(@AuthenticationPrincipal AuthenticatedUser me,
			@RequestAttribute(name = JwtAuthenticationFilter.SESSION_ID_ATTR, required = false) UUID sid,
			@Valid @RequestBody UpdateBusinessProfileRequest body) {
		reauth.require(sid);
		return ApiResponse.of(profiles.updateBusiness(me.id(), body));
	}

	@PatchMapping("/manager")
	public ApiResponse<ProfileResponse> changeManager(@AuthenticationPrincipal AuthenticatedUser me,
			@RequestAttribute(name = JwtAuthenticationFilter.SESSION_ID_ATTR, required = false) UUID sid,
			@Valid @RequestBody ChangeManagerRequest body) {
		reauth.require(sid);
		return ApiResponse.of(profiles.changeManager(me.id(), body));
	}

}
