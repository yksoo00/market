package com.company.market.user.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 개인정보 화면 비밀번호 재확인. 상한은 가입 비밀번호 규칙(32자) */
public record ReauthRequest(
		@NotBlank(message = "비밀번호를 입력하세요.") @Size(max = 32, message = "비밀번호는 32자 이하입니다.") String password) {
}
