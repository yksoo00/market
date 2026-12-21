package com.company.market.user.dto;

import java.util.Map;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 기업 개인정보 수정. 수치·문구는 SignupBusinessRequest 와 같다. 회사명·사업자번호·개업일·담당자 이름·휴대폰은 칸이 없고
 * 보내면 400 (담당자는 PATCH /users/me/manager 로 본인인증 후).
 */
public record UpdateBusinessProfileRequest(
		@NotBlank(message = "이메일을 입력하세요.") @Size(max = 100, message = "이메일은 100자 이하입니다.")
		@Email(message = "이메일 형식이 올바르지 않습니다.") String email,
		@NotBlank(message = "연락 수단을 선택하세요.")
		@Pattern(regexp = "^[123]$", message = "연락 수단을 선택하세요.") String contactMethod,
		@Size(max = 20, message = "회사 전화번호는 20자 이하입니다.") String companyTel,
		@NotBlank(message = "주소를 입력하세요.") @Size(max = 200, message = "주소는 200자 이하입니다.") String companyAddress,
		@JsonAnySetter @Size(max = 0, message = "바꿀 수 없는 항목이 들어 있습니다.") Map<String, Object> unknown) {
}
