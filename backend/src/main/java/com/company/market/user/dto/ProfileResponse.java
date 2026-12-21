package com.company.market.user.dto;

import com.company.market.user.domain.User;
import com.company.market.user.domain.UserKind;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * 마이페이지 개인정보 수정 화면의 내 정보. "PII 는 어느 응답에도 없다"의 유일한 예외로, 비밀번호 재확인을 통과한 본인에게만 나간다
 * (security.md "개인정보"). 로그인 아이디·원래 휴대폰 번호는 넣지 않는다 — 휴대폰은 가운데를 가린 값만.
 * 개인은 name·nickname·nicknameUsage·address, 기업은 managerName·busRegId·company* 칸이 차고 나머지는 빠진다.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ProfileResponse(UserKind kind, String name, String managerName, String phoneMasked, String email,
		String nickname, String nicknameUsage, String address, String contactMethod, String busRegId, String companyType,
		String companyName, String companyOpenDate, String companyTel, String companyAddress) {

	public static ProfileResponse from(User u) {
		String phone = maskPhone(u.getPhone());
		if (u.getKind() == UserKind.BUSINESS) {
			return new ProfileResponse(u.getKind(), null, u.getName(), phone, u.getEmail(), null, null, null,
					u.getContactMethod(), u.getBusRegId(), u.getCompanyType(), u.getCompanyName(), u.getCompanyOpenDate(),
					u.getCompanyTel(), u.getCompanyAddress());
		}
		return new ProfileResponse(u.getKind(), u.getName(), null, phone, u.getEmail(), u.getUserNickname(),
				u.getNicknameUsage(), u.getUserAddress(), u.getContactMethod(), null, null, null, null, null, null);
	}

	/** 01012345678 → 010-****-5678, 0161234567 → 016-***-4567. 형식이 다르면 보여 주지 않는다 */
	static String maskPhone(String phone) {
		if (phone == null || !phone.matches("\\d{10,11}")) {
			return null;
		}
		return phone.substring(0, 3) + "-" + "*".repeat(phone.length() - 7) + "-" + phone.substring(phone.length() - 4);
	}

}
