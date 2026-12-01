package com.company.market.listing.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ProdStatesTest {

	@Test
	@DisplayName("미개봉 > 단순 개봉 > 중고 3단계 순서")
	void order() {
		assertThat(ProdStates.rank("미개봉")).isZero();
		assertThat(ProdStates.rank("단순 개봉")).isEqualTo(1);
		assertThat(ProdStates.rank("중고")).isEqualTo(2);
		assertThat(ProdStates.rank("신품")).isEqualTo(-1);
		assertThat(ProdStates.LABELS).hasSize(3);
	}

	@Test
	@DisplayName("목록 밖 값(레거시 자유 글)·null 은 -1, 앞뒤 공백은 무시")
	void unknown() {
		assertThat(ProdStates.rank("양호")).isEqualTo(-1);
		assertThat(ProdStates.rank(null)).isEqualTo(-1);
		assertThat(ProdStates.rank(" 미개봉 ")).isZero();
	}

}
