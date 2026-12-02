package com.company.market.user.dto;


import com.company.market.user.domain.User;
import com.company.market.user.domain.UserKind;

/** 내 정보. 이름·이메일·휴대폰은 PII 라 넣지 않는다 (security.md "개인정보"). 화면 표시는 nickname 만 */
public record MeResponse(String id, UserKind kind, String nickname, boolean admin) {

	/** admin 은 화면(헤더 버튼)을 보일지 정하는 표시용 값이다. 권한 판단은 서버(AdminInterceptor)가 한다 */
	public static MeResponse from(User u, boolean admin) {
		return new MeResponse(u.getLoginId(), u.getKind(), u.getNickname(), admin);
	}

}
