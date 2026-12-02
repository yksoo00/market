package com.company.market.trade.dto;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/** 판매자 sellerId 는 로그인 아이디라 20자까지 받는다 (2026-12-02 — 전엔 uid 11자라 12~20자 아이디의 매물은 구매·견적·담기·비교가 400 이었다) */
class SellerIdLengthTest {

	private static final Validator VALIDATOR = Validation.buildDefaultValidatorFactory().getValidator();

	private static boolean accepts(Class<?> type, String sellerId) {
		return VALIDATOR.validateValue(type, "sellerId", sellerId).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(classes = { TradeCreateRequest.class, CartAddRequest.Item.class, CompareRequest.Item.class, QuoteCreateRequest.Item.class })
	@DisplayName("sellerId 는 20자까지 통과하고 21자는 거절한다")
	void acceptsUpTo20(Class<?> type) {
		assertThat(accepts(type, "a".repeat(20))).as(type.getSimpleName() + " 20자").isTrue();
		assertThat(accepts(type, "a".repeat(21))).as(type.getSimpleName() + " 21자").isFalse();
		assertThat(accepts(type, "")).as(type.getSimpleName() + " 빈 값").isFalse();
	}

}
