package com.company.market.listing.service;

import com.company.market.listing.domain.Listing;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ListingWarrantyUntilTest {

	private static String until(String regDate, int days) {
		return Listing.builder().regDate(regDate).warrantyPeriod(days).build().warrantyUntil();
	}

	@Test
	@DisplayName("만료일은 등록일시(UTC)의 한국 날짜 + 일수 — 15시 UTC 부터 다음 날")
	void usesSeoulDate() {
		assertThat(until("20261130145959", 90)).isEqualTo("2027-02-28");
		assertThat(until("20261130230000", 90)).isEqualTo("2027-03-01");
	}

}
