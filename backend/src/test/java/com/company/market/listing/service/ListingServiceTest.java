package com.company.market.listing.service;

import com.company.market.user.service.UserPublicIds;
import com.company.market.TestUids;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import com.company.market.common.exception.ApiException;
import com.company.market.common.exception.ErrorCode;
import com.company.market.common.exception.ValidationException;
import com.company.market.common.storage.UploadService;
import com.company.market.listing.domain.CategoryFragments;
import com.company.market.listing.domain.Product;
import com.company.market.listing.dto.ListingCreateRequest;
import com.company.market.listing.repository.ListingRepository;
import com.company.market.listing.repository.ListingSearchRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ListingServiceTest {

	@Mock
	ListingRepository listings;

	@Mock
	ProductService products;

	@Mock
	ListingSearchRepository searchRepository;

	@Mock
	UploadService uploads;

	@Mock
	CategoryService categories;

	@Test
	@DisplayName("같은 사용자의 같은 초 매물이 이미 있으면 저장하지 않고 409 LISTING_DUPLICATE_REG_TIME")
	void rejectsSameSecondBeforeSaving() {
		Clock clock = Clock.fixed(Instant.parse("2026-09-29T12:00:00Z"), ZoneOffset.UTC);
		ListingService service = new ListingService(listings, searchRepository, products, categories, uploads, clock, mock(ApplicationEventPublisher.class), mock(UserPublicIds.class));
		String userId = TestUids.random();
		when(categories.resolveMinor("P01-Q01-R001")).thenReturn(new CategoryFragments("P01", "Q01", "R001"));
		when(products.findOrCreate(any())).thenReturn(Product.builder().prodId("ELEC00010001").regDate("20260929120000")
			.majorCategory("P01").middleCategory("Q01").minorCategory("R001").prodName("노트북").prodBrand("삼성").build());
		when(listings.existsByUserIdAndRegDate(userId, "20260929120000")).thenReturn(true);

		ListingCreateRequest req = new ListingCreateRequest(null, "P01-Q01-R001", "노트북", null, "삼성", null, null, null, null, null, null,
			"판매", "미개봉", 1000, 1, null, null, "2099-12-31", null, null, List.of("p.jpg"), null, null, null, null, null, null, null);

		assertThatThrownBy(() -> service.create(userId, req))
			.isInstanceOf(ApiException.class)
			.extracting(e -> ((ApiException) e).getCode()).isEqualTo(ErrorCode.LISTING_DUPLICATE_REG_TIME);
		verify(listings, never()).saveAndFlush(any());
	}

	@Test
	@DisplayName("한국 날짜 기준: UTC 23:30(한국 다음 날 08:30)에 한국 오늘을 제공가능일로 넣으면 통과")
	void datesUseSeoulToday() {
		Clock clock = Clock.fixed(Instant.parse("2026-10-01T23:30:00Z"), ZoneOffset.UTC);
		ListingService service = new ListingService(listings, searchRepository, products, categories, uploads, clock, mock(ApplicationEventPublisher.class), mock(UserPublicIds.class));
		when(categories.resolveMinor("P01-Q01-R001")).thenReturn(new CategoryFragments("P01", "Q01", "R001"));
		when(products.findOrCreate(any())).thenReturn(Product.builder().prodId("ELEC00010001").regDate("20261001233000")
			.majorCategory("P01").middleCategory("Q01").minorCategory("R001").prodName("노트북").prodBrand("삼성").build());

		service.create(TestUids.random(), new ListingCreateRequest(null, "P01-Q01-R001", "노트북", null, "삼성", null, null, null, null, null, null,
				"판매", "미개봉", 1000, 1, null, null, "2026-10-02", null, null, List.of("p.jpg"), null, null, null, null, null, null, null));

		assertThatThrownBy(() -> service.create(TestUids.random(), new ListingCreateRequest(null, "P01-Q01-R001", "노트북", null, "삼성",
				null, null, null, null, null, null, "판매", "미개봉", 1000, 1, null, null, "2026-10-01", null, null, List.of("p.jpg"), null, null, null, null, null, null, null)))
			.isInstanceOfSatisfying(ValidationException.class, e -> assertThat(e.getFields()).containsKey("deliveryDate"));
	}

}
