package com.company.market.user.dto;

import java.util.Map;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** 기업 담당자 교체. 이름·휴대폰·이메일 규칙은 SignupBusinessRequest 의 담당자 칸과 같다 */
public record ChangeManagerRequest(
		@NotBlank(message = "본인인증을 진행하세요.") String verificationToken,
		@NotBlank(message = "담당자명을 입력하세요.")
		@Pattern(regexp = "^[가-힣A-Za-z][가-힣A-Za-z ]{0,28}[가-힣A-Za-z]$", message = "담당자명은 한글·영문 2~30자입니다.") String name,
		@NotBlank(message = "휴대폰 번호를 입력하세요.")
		@Pattern(regexp = "^01[016789]\\d{8}$", message = "휴대폰 번호 형식이 올바르지 않습니다.") String phone,
		@NotBlank(message = "이메일을 입력하세요.") @Size(max = 100, message = "이메일은 100자 이하입니다.")
		@Email(message = "이메일 형식이 올바르지 않습니다.") String email,
		@JsonAnySetter @Size(max = 0, message = "바꿀 수 없는 항목이 들어 있습니다.") Map<String, Object> unknown) {
}
