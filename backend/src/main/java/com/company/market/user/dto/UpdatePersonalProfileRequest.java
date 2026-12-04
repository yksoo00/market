package com.company.market.user.dto;

import java.util.Map;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 개인 개인정보 수정. 수치·문구는 SignupPersonalRequest 와 같다 (security.md "입력 검증 > 계정").
 * 실명·휴대폰은 바꿀 수 없어 칸이 없고, 보내면 무시하지 않고 400 으로 거절한다 — Spring Boot 는 모르는 필드를 무시하므로 unknown 에 모아 검증한다.
 * "별명 사용(Y)이면 별명 필수"·별명 중복은 ProfileService 에서.
 */
public record UpdatePersonalProfileRequest(
		@NotBlank(message = "이메일을 입력하세요.") @Size(max = 100, message = "이메일은 100자 이하입니다.")
		@Email(message = "이메일 형식이 올바르지 않습니다.") String email,
		@Size(min = 2, max = 20, message = "닉네임은 2~20자입니다.") String nickname,
		@NotBlank(message = "별명 사용 여부를 선택하세요.")
		@Pattern(regexp = "^[YN]$", message = "별명 사용 여부를 선택하세요.") String nicknameUsage,
		@Size(max = 200, message = "주소는 200자 이하입니다.") String address,
		@NotBlank(message = "연락 수단을 선택하세요.")
		@Pattern(regexp = "^[123]$", message = "연락 수단을 선택하세요.") String contactMethod,
		@JsonAnySetter @Size(max = 0, message = "바꿀 수 없는 항목이 들어 있습니다.") Map<String, Object> unknown) {
}
