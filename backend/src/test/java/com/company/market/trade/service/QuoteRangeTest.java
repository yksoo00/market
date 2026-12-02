package com.company.market.trade.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** 견적 조정 허용 단가 범위 — 내 직전 제안과 상대 직전 제안 사이, 양 끝 제외 (사용자 결정 2026-12-02) */
class QuoteRangeTest {

	@Test
	@DisplayName("판매자: 내 직전 제안(등록단가)과 상대 직전 제안(구매자 요청) 사이, 양 끝은 안 된다")
	void sellerRangeExcludesBothEnds() {
		QuoteRange range = QuoteRange.of(1000, 800, true);
		assertThat(range.low()).isEqualTo(800);
		assertThat(range.high()).isEqualTo(1000);
		assertThat(range.contains(801)).isTrue();
		assertThat(range.contains(999)).isTrue();
		assertThat(range.contains(800)).isFalse();
		assertThat(range.contains(1000)).isFalse();
		assertThat(range.contains(799)).isFalse();
		assertThat(range.contains(1001)).isFalse();
	}

	@Test
	@DisplayName("구매자: 내 직전 제안(처음 요청)과 상대 직전 제안(판매자 조정) 사이")
	void buyerRangeExcludesBothEnds() {
		QuoteRange range = QuoteRange.of(800, 900, false);
		assertThat(range.low()).isEqualTo(800);
		assertThat(range.high()).isEqualTo(900);
		assertThat(range.contains(850)).isTrue();
		assertThat(range.contains(800)).isFalse();
		assertThat(range.contains(900)).isFalse();
	}

	@Test
	@DisplayName("사이에 정수가 없으면 비어 있다 (800 과 801)")
	void emptyWhenNoIntegerBetween() {
		assertThat(QuoteRange.of(801, 800, true).isEmpty()).isTrue();
		assertThat(QuoteRange.of(802, 800, true).isEmpty()).isFalse();
	}

	@Test
	@DisplayName("내 직전 제안을 모르면(이력 없음) 상대 쪽 끝만: 판매자는 아래 끝, 구매자는 위 끝")
	void unknownOwnPreviousUsesCounterpartEndOnly() {
		QuoteRange seller = QuoteRange.of(null, 800, true);
		assertThat(seller.low()).isEqualTo(800);
		assertThat(seller.high()).isNull();
		assertThat(seller.contains(801)).isTrue();
		assertThat(seller.contains(800)).isFalse();
		assertThat(seller.isEmpty()).isFalse();

		QuoteRange buyer = QuoteRange.of(null, 900, false);
		assertThat(buyer.low()).isNull();
		assertThat(buyer.high()).isEqualTo(900);
		assertThat(buyer.contains(899)).isTrue();
		assertThat(buyer.contains(900)).isFalse();
	}

}
