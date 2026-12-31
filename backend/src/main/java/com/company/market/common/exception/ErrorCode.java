package com.company.market.common.exception;

import org.springframework.http.HttpStatus;

/**
 * API 오류 코드 전부. 기능별(Login/Signup)로 쪼개지 않고 "무슨 문제인가" 기준 하나의 목록 — 같은 문제(VALIDATION,
 * UNAUTHENTICATED …)가 여러 기능에서 나오기 때문. 이름은 프론트 `messages/*.ts` 의 errors 키와 1:1 이라 이 파일이
 * 프론트와의 계약이다. 새 코드를 넣으면 프론트 문구도 같은 PR 에서.
 */
public enum ErrorCode {

	// 공통
	VALIDATION(HttpStatus.BAD_REQUEST, "입력값을 확인해 주세요."),
	BAD_REQUEST(HttpStatus.BAD_REQUEST, "요청 형식이 올바르지 않습니다."),
	UNAUTHENTICATED(HttpStatus.UNAUTHORIZED, "로그인이 필요합니다."),
	FORBIDDEN(HttpStatus.FORBIDDEN, "권한이 없습니다."),
	NOT_FOUND(HttpStatus.NOT_FOUND, "없는 경로입니다."),
	RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS, "시도가 너무 많습니다. 잠시 후 다시 시도하세요."),
	INTERNAL(HttpStatus.INTERNAL_SERVER_ERROR, "일시적인 오류가 발생했습니다."),
	SIGNUP_DAILY_LIMIT(HttpStatus.SERVICE_UNAVAILABLE, "오늘 가입 가능한 인원을 넘었습니다. 내일 다시 시도해 주세요."),
	REQUEST_IN_PROGRESS(HttpStatus.CONFLICT, "같은 요청을 처리하고 있습니다. 잠시 후 다시 시도해 주세요."),

	// 인증
	INVALID_CREDENTIALS(HttpStatus.UNAUTHORIZED, "아이디 또는 비밀번호가 맞지 않습니다."),
	LOCKED(HttpStatus.TOO_MANY_REQUESTS, "로그인을 5회 이상 실패해 10분간 잠겼습니다."),
	SESSION_EXPIRED(HttpStatus.UNAUTHORIZED, "다시 로그인해 주세요."),
	// 개인정보 화면 비밀번호 재확인. 로그인 오류(INVALID_CREDENTIALS 401·LOCKED)를 쓰지 않는다 — 401 은 프론트가 토큰 만료로 처리하고 LOCKED 문구는 로그인을 말한다
	REAUTH_REQUIRED(HttpStatus.FORBIDDEN, "비밀번호를 다시 확인해 주세요."),
	REAUTH_PASSWORD_MISMATCH(HttpStatus.BAD_REQUEST, "비밀번호가 맞지 않습니다."),
	REAUTH_LOCKED(HttpStatus.TOO_MANY_REQUESTS, "비밀번호 확인을 5회 이상 실패해 10분간 잠겼습니다."),

	// 가입
	DUPLICATE_LOGIN_ID(HttpStatus.CONFLICT, "이미 사용 중인 아이디입니다."),
	DUPLICATE_NICKNAME(HttpStatus.CONFLICT, "이미 사용 중인 닉네임입니다."),
	DUPLICATE_BIZ_NO(HttpStatus.CONFLICT, "이미 가입된 사업자등록번호입니다."),
	ALREADY_REGISTERED(HttpStatus.CONFLICT, "이미 가입된 회원입니다. 아이디 찾기를 이용해 주세요."),
	VERIFICATION_EXPIRED(HttpStatus.GONE, "본인인증이 만료되었습니다. 처음부터 다시 진행해 주세요."),
	BUSINESS_VERIFICATION_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "사업자 인증 연동이 아직 준비되지 않았습니다."),

	// 소셜 로그인. OAUTH_FAILED·OAUTH_EMAIL_REQUIRED·EMAIL_ALREADY_REGISTERED 는 콜백 리다이렉트 ?error= 로도 나간다
	OAUTH_EXPIRED(HttpStatus.GONE, "로그인 정보가 만료되었습니다. 다시 로그인해 주세요."),
	OAUTH_FAILED(HttpStatus.BAD_REQUEST, "소셜 로그인에 실패했습니다. 다시 시도해 주세요."),
	OAUTH_EMAIL_REQUIRED(HttpStatus.BAD_REQUEST, "이메일 제공에 동의해야 가입할 수 있습니다."),
	EMAIL_ALREADY_REGISTERED(HttpStatus.CONFLICT, "이미 다른 방식으로 가입된 이메일입니다."),

	// 매물
	LISTING_DUPLICATE_REG_TIME(HttpStatus.CONFLICT, "같은 시각에 이미 등록된 매물이 있습니다. 다시 시도해 주세요."),
	LISTING_NOT_FOUND(HttpStatus.NOT_FOUND, "매물을 찾을 수 없습니다."),
	PRODUCT_SHARED(HttpStatus.UNPROCESSABLE_ENTITY, "다른 매물과 같이 쓰는 상품 정보라 고칠 수 없습니다."),
	LISTING_COMPLETED(HttpStatus.CONFLICT, "거래가 끝난 매물입니다."),
	FREE_SHARE_NO_QUOTE(HttpStatus.CONFLICT, "무료나눔 매물은 견적을 보낼 수 없습니다."),
	LISTING_HAS_TRADES(HttpStatus.CONFLICT, "거래 내역이 있는 매물은 삭제할 수 없습니다."),
	LISTING_STOCK_CHANGED(HttpStatus.CONFLICT, "재고가 그 사이 바뀌었습니다. 새로 불러온 뒤 다시 수정해 주세요."),
	LISTING_BULK_INVALID(HttpStatus.CONFLICT, "등록할 수 없는 줄이 있어요. 줄마다 사유를 확인해 주세요."),
	LISTING_PRODUCT_LOCKED(HttpStatus.CONFLICT, "구매요청·수락된 견적·구매확정이 있는 매물은 상품을 바꿀 수 없습니다."),
	LISTING_TERMS_LOCKED(HttpStatus.CONFLICT, "구매요청이나 수락된 견적이 있는 매물은 상품 상태와 제공가능일을 바꿀 수 없습니다."),

	// 거래
	TRADE_NOT_FOUND(HttpStatus.NOT_FOUND, "거래를 찾을 수 없습니다."),
	TRADE_OWN_LISTING(HttpStatus.FORBIDDEN, "내 매물은 구매할 수 없습니다."),
	TRADE_OUT_OF_STOCK(HttpStatus.CONFLICT, "재고가 부족합니다."),
	TRADE_PRICE_CHANGED(HttpStatus.CONFLICT, "매물 단가가 바뀌었습니다. 새 단가를 확인해 주세요."),
	TRADE_NOT_PENDING(HttpStatus.CONFLICT, "이미 확정되었거나 취소된 거래입니다."),
	TRADE_ID_EXHAUSTED(HttpStatus.CONFLICT, "주문이 몰려 있습니다. 잠시 후 다시 시도해 주세요."),
	QUOTE_ALREADY_REQUESTED(HttpStatus.CONFLICT, "같은 매물의 견적 요청이 겹쳤습니다. 다시 시도해 주세요."),
	QUOTE_IN_PROGRESS(HttpStatus.CONFLICT, "이미 협상 중인 견적이 있습니다. 구매내역에서 조정하거나 취소한 뒤 다시 요청해 주세요."),
	QUOTE_ALREADY_ACCEPTED(HttpStatus.CONFLICT, "이미 수락된 견적이 있습니다. 구매내역에서 구매하거나 취소한 뒤 다시 요청해 주세요."),
	QUOTE_ADJUST_LIMIT(HttpStatus.CONFLICT, "조정은 3번까지 할 수 있습니다."),
	CART_FULL(HttpStatus.CONFLICT, "장바구니는 100개까지 담을 수 있습니다."),
	COMPARE_COUNT(HttpStatus.BAD_REQUEST, "1~4개를 골라 비교할 수 있어요."),
	COMPARE_FULL(HttpStatus.BAD_REQUEST, "비교는 4개까지 담을 수 있어요."),
	COMPARE_CATEGORY_MISMATCH(HttpStatus.BAD_REQUEST, "같은 카테고리(소분류) 상품끼리만 비교할 수 있어요."),

	// 업로드
	UPLOAD_INVALID_TYPE(HttpStatus.BAD_REQUEST, "올릴 수 없는 파일 형식입니다."),
	UPLOAD_TOO_LARGE(HttpStatus.CONTENT_TOO_LARGE, "파일이 너무 큽니다."),
	STORAGE_FULL(HttpStatus.SERVICE_UNAVAILABLE, "지금은 파일을 올릴 수 없습니다. 잠시 후 다시 시도해 주세요.");

	private final HttpStatus status;

	private final String message;

	ErrorCode(HttpStatus status, String message) {
		this.status = status;
		this.message = message;
	}

	public HttpStatus status() {
		return status;
	}

	public String message() {
		return message;
	}

}
