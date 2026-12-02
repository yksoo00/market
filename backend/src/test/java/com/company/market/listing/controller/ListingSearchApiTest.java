package com.company.market.listing.controller;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.company.market.TestInfraConfiguration;
import com.company.market.common.auth.AuthCookies;
import com.company.market.common.auth.JwtProvider;
import com.company.market.common.crypto.PiiHasher;
import com.company.market.listing.domain.Listing;
import com.company.market.listing.domain.Product;
import com.company.market.listing.repository.ListingRepository;
import com.company.market.listing.repository.ProductRepository;
import com.company.market.user.domain.User;
import com.company.market.user.domain.UserKind;
import com.company.market.user.repository.UserRepository;
import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 매물 목록 검색·필터 (스펙 docs/superpowers/specs/2026-10-02-search-api-design.md).
 * 데이터는 등록 API 대신 repository 로 직접 만든다 — 등록 입력 규칙이 바뀌어도 검색 조건만 검증하게.
 */
@Import(TestInfraConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ListingSearchApiTest {

	@Autowired
	MockMvc mvc;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	UserRepository users;

	@Autowired
	PiiHasher hasher;

	@Autowired
	ListingRepository listingRepository;

	@Autowired
	ProductRepository productRepository;

	@Autowired
	JwtProvider jwtProvider;

	String userId;

	@BeforeEach
	void setUp() {
		jdbc.update("delete from trd_prod_reg");
		jdbc.update("delete from trd_prod_master");
		jdbc.update("delete from trd_user_info");
		User user = users.saveAndFlush(User.builder().kind(UserKind.PERSONAL).loginId("searchtester")
			.passwordHash("$2a$12$hash").nickname("searchtester").email("searchtester@example.com")
			.name("홍길동").phone("01012340000").phoneHash(hasher.hash("01012340000")).build());
		userId = user.getLoginId();
	}

	// 다른 테스트 클래스에 흔적을 남기지 않는다: 매물이 남으면 그쪽의 "사용자 전체 삭제"가 FK 로 실패한다
	@AfterEach
	void cleanUp() {
		jdbc.update("delete from trd_prod_reg");
		jdbc.update("delete from trd_prod_master");
		jdbc.update("delete from trd_user_info");
	}

	private void expectInvalid(String field, String... params) throws Exception {
		MockHttpServletRequestBuilder req = get("/api/v1/listings");
		for (int i = 0; i < params.length; i += 2) {
			req.param(params[i], params[i + 1]);
		}
		mvc.perform(req)
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("VALIDATION"))
			.andExpect(jsonPath("$.fields." + field).isString());
	}

	@Test
	@DisplayName("범위 밖·형식 오류 파라미터는 400 VALIDATION 과 해당 필드")
	void outOfRangeParamsAre400() throws Exception {
		expectInvalid("minStock", "minStock", "100001");
		expectInvalid("minPrice", "minPrice", "-1");
		expectInvalid("maxPrice", "maxPrice", "1000000001");
		expectInvalid("q", "q", "가".repeat(101));
		expectInvalid("field", "field", "foo");
		expectInvalid("status", "status", "foo");
		expectInvalid("deliveryBy", "deliveryBy", "2026-13-01");
	}

	@Test
	@DisplayName("형 변환 실패 문구에 Java 내부 정보(클래스명·입력값)를 담지 않는다")
	void typeMismatchMessageHidesInternals() throws Exception {
		mvc.perform(get("/api/v1/listings").param("minPrice", "abc"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.fields.minPrice").value("형식이 올바르지 않습니다."));
	}

	@Test
	@DisplayName("빈 field·status 는 생략과 같다 (기본값 all)")
	void blankFieldAndStatusMeanDefault() throws Exception {
		saveFour();
		assertThat(regDates("field", "", "status", "")).containsExactly(A, B, C, D);
	}

	@Test
	@DisplayName("검색어 100자는 앞뒤 공백을 뺀 길이로 센다")
	void queryLengthCountsAfterTrim() throws Exception {
		mvc.perform(get("/api/v1/listings").param("q", "  " + "가".repeat(100) + "  ")).andExpect(status().isOk());
	}

	@Test
	@DisplayName("최소 가격이 최대 가격보다 크면 400, 오류는 maxPrice 에")
	void minPriceOverMaxIs400() throws Exception {
		expectInvalid("maxPrice", "minPrice", "10", "maxPrice", "5");
	}

	private void save(String prodId, String regDate, String name, String prodNo, String brand, int price, int stock,
			String deliveryDate) {
		productRepository.saveAndFlush(Product.builder().prodId(prodId).majorCategory("P01").middleCategory("Q01").minorCategory("R001").prodName(name)
			.prodNo(prodNo).prodBrand(brand).regDate(regDate).build());
		listingRepository.saveAndFlush(Listing.builder().userId(userId).regDate(regDate).prodId(prodId).tradeType("등록")
			.prodState("양호").salesUnitPrice(price).salesQuantity(Math.max(stock, 1)).minOrderQuantity(1).orderUnit(1)
			.stockQuantity(stock).deliveryDate(deliveryDate == null ? "2099-12-31" : deliveryDate).build());
	}

	/** 10-01 검색 결과 프론트 필터 테스트(lib/search.test.ts)의 사례를 옮긴 4건. 최신순 = A, B, C, D */
	private String saveOtherUsersListing(String prodId, String regDate, String name) {
		String other = users.saveAndFlush(User.builder().kind(UserKind.PERSONAL).loginId("searchother")
			.passwordHash("$2a$12$hash").nickname("searchother").email("searchother@example.com")
			.name("김철수").phone("01012340009").phoneHash(hasher.hash("01012340009")).build()).getLoginId();
		productRepository.saveAndFlush(Product.builder().prodId(prodId).majorCategory("P01").middleCategory("Q01").minorCategory("R001").prodName(name)
			.prodBrand("남의것").regDate(regDate).build());
		listingRepository.saveAndFlush(Listing.builder().userId(other).regDate(regDate).prodId(prodId).tradeType("등록")
			.prodState("미개봉").salesUnitPrice(1000).salesQuantity(1).minOrderQuantity(1).orderUnit(1).stockQuantity(1).deliveryDate("2026-12-31").build());
		return other;
	}

	private Cookie mine() {
		return new Cookie(AuthCookies.ACCESS, jwtProvider.createAccessToken(userId));
	}

	@Test
	@DisplayName("mine=true 면 내 글만 — 남의 글 제외, 검색어·상태 조건과 함께")
	void mineTrueReturnsOnlyMyListings() throws Exception {
		saveFour();
		saveOtherUsersListing("ELEC00010009", "20261001090009", "LM324 남의 것");

		String body = mvc.perform(get("/api/v1/listings").param("mine", "true").param("status", "all").cookie(mine()))
			.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		assertThat((List<String>) JsonPath.read(body, "$.data.items[*].regDate")).containsExactly(A, B, C, D);
		assertThat((Integer) JsonPath.read(body, "$.data.total")).isEqualTo(4);

		// 검색어는 남의 글(LM324 남의 것)에도 맞지만 내 글만 나온다. 상태 조건도 같이 걸린다
		body = mvc.perform(get("/api/v1/listings").param("mine", "true").param("q", "lm324").param("status", "all").cookie(mine()))
			.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		assertThat((List<String>) JsonPath.read(body, "$.data.items[*].regDate")).containsExactly(A);
		body = mvc.perform(get("/api/v1/listings").param("mine", "true").param("status", "completed").cookie(mine()))
			.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		assertThat((List<String>) JsonPath.read(body, "$.data.items[*].regDate")).containsExactly(D);
	}

	@Test
	@DisplayName("mine=true 를 비로그인으로 부르면 401 UNAUTHENTICATED")
	void mineTrueRequiresLogin() throws Exception {
		mvc.perform(get("/api/v1/listings").param("mine", "true"))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
	}

	@Test
	@DisplayName("비로그인 검색 응답과 커서에 판매자 로그인 아이디가 없고 공개용 uid 가 나온다 (2026-12-02)")
	void searchResponseCarriesPublicIdOnly() throws Exception {
		for (int i = 0; i < 21; i++) {
			save("ELEC0004%04d".formatted(i), "202610040900%02d".formatted(i), "공개" + i, null, "삼성", 1000, 1, null);
		}
		String uid = jdbc.queryForObject("select uid from trd_user_info where user_id = ?", String.class, userId);

		String first = mvc.perform(get("/api/v1/listings")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		assertThat((List<String>) JsonPath.read(first, "$.data.items[*].userId")).hasSize(20).containsOnly(uid);
		assertThat(first).doesNotContain(userId);
		String cursor = JsonPath.read(first, "$.data.nextCursor");

		// 커서도 uid 로 이어진다 — 둘째 장이 이어지고 로그인 아이디는 없다
		String second = mvc.perform(get("/api/v1/listings").param("cursor", cursor)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		assertThat((List<String>) JsonPath.read(second, "$.data.items")).hasSize(1);
		assertThat(second).doesNotContain(userId);

		// 내 매물 목록도 같다 (프론트가 이 값으로 주소를 만든다)
		String mine = mvc.perform(get("/api/v1/listings/mine").cookie(mine())).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		assertThat((List<String>) JsonPath.read(mine, "$.data.items[*].userId")).isNotEmpty().containsOnly(uid);
	}

	@Test
	@DisplayName("사용자 행이 없는 판매자의 매물은 uid 가 없어 커서를 주지 않고 거기서 끝난다 — 원본 문자열을 커서에 싣지 않는다 (2026-12-02)")
	void sellerWithoutUserRowEndsPaging() throws Exception {
		for (int i = 0; i < 21; i++) {
			String prodId = "ORPH0001%04d".formatted(i);
			productRepository.saveAndFlush(Product.builder().prodId(prodId).majorCategory("P01").middleCategory("Q01").minorCategory("R001")
				.prodName("고아" + i).prodBrand("삼성").regDate("202610050900%02d".formatted(i)).build());
			listingRepository.saveAndFlush(Listing.builder().userId("orphanseller").regDate("202610050900%02d".formatted(i)).prodId(prodId)
				.tradeType("등록").prodState("양호").salesUnitPrice(1000).salesQuantity(1).minOrderQuantity(1).orderUnit(1)
				.stockQuantity(1).deliveryDate("2099-12-31").build());
		}

		String first = mvc.perform(get("/api/v1/listings")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		assertThat((List<String>) JsonPath.read(first, "$.data.items")).hasSize(20);
		assertThat(JsonPath.<Object>read(first, "$.data.nextCursor")).isNull();
		assertThat(first).doesNotContain("orphanseller");
	}

	@Test
	@DisplayName("커서의 사용자 값이 uid 로 풀리지 않으면(로그인 아이디·임의 글자·옛 커서) 첫 페이지와 같다 — 비교 결과로 판매자 로그인 아이디를 알아낼 수 없다 (2026-12-02)")
	void cursorWithoutResolvableUidActsAsFirstPage() throws Exception {
		for (int i = 0; i < 3; i++) {
			save("ELEC0005%04d".formatted(i), "202610060900%02d".formatted(i), "오라클" + i, null, "삼성", 1000, 1, null);
		}
		String first = mvc.perform(get("/api/v1/listings")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		List<String> expected = JsonPath.read(first, "$.data.items[*].regDate");
		assertThat(expected).hasSize(3);

		// 가운데 매물의 regDate 에 로그인 아이디·접두사·임의 글자를 붙여 보내도 키셋 비교에 쓰이지 않는다
		String middle = expected.get(1);
		for (String guess : new String[] { userId, userId.substring(0, 3), "zzzz", "0", "UP000000000" }) {
			String body = mvc.perform(get("/api/v1/listings").param("cursor", middle + "_" + guess)).andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();
			assertThat((List<String>) JsonPath.read(body, "$.data.items[*].regDate")).as("cursor 사용자 값 " + guess).isEqualTo(expected);
		}
	}

	@Test
	@DisplayName("mine=true 커서 다음 페이지도 내 글만, total 도 내 글 수")
	void mineTrueCursorStaysMine() throws Exception {
		for (int i = 0; i < 21; i++) {
			save("ELEC0002%04d".formatted(i), "202610020900%02d".formatted(i), "내것" + i, null, "삼성", 1000, 1, null);
		}
		// 내 글보다 최신인 남의 글: 첫 페이지 맨 앞에 끼면 안 된다
		saveOtherUsersListing("ELEC00030001", "20261003090000", "남의 최신");

		String first = mvc.perform(get("/api/v1/listings").param("mine", "true").param("status", "all").cookie(mine()))
			.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		assertThat((List<String>) JsonPath.read(first, "$.data.items")).hasSize(20);
		assertThat((Integer) JsonPath.read(first, "$.data.total")).isEqualTo(21);
		assertThat((List<String>) JsonPath.read(first, "$.data.items[*].prodName")).doesNotContain("남의 최신");
		String cursor = JsonPath.read(first, "$.data.nextCursor");

		String second = mvc.perform(get("/api/v1/listings").param("mine", "true").param("status", "all").param("cursor", cursor).cookie(mine()))
			.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		assertThat((List<String>) JsonPath.read(second, "$.data.items")).hasSize(1);
		assertThat((List<String>) JsonPath.read(second, "$.data.items[*].prodName")).doesNotContain("남의 최신");
	}

	private void saveFour() {
		save("ELEC00010001", "20261001090004", "LM324AD", "LM324AD", "STMICROELECTRONICS", 320, 500, "2026-10-08");
		save("ELEC00010002", "20261001090003", "PowerEdge R740 2U", "R740-4210", "Dell", 3_500_000, 2, "2026-10-15");
		save("ELEC00010003", "20261001090002", "Catalyst 9300 48P PoE+", "C9300-48P-E", "Cisco", 1_900_000, 30, null);
		save("ELEC00010004", "20261001090001", "A100 80GB PCIe", null, "NVIDIA", 18_500_000, 0, "2026-11-30");
		jdbc.update("update trd_prod_reg set dt_expire = '20261002100000' where reg_date = '20261001090001'");
	}

	private static final String A = "20261001090004";
	private static final String B = "20261001090003";
	private static final String C = "20261001090002";
	private static final String D = "20261001090001";

	/** "이름", "값" 쌍으로 파라미터를 받는다. URL 문자열에 끼우면 MockMvc 가 %·공백을 한 번 더 인코딩해 다른 값을 검사하게 된다 */
	private List<String> regDates(String... params) throws Exception {
		MockHttpServletRequestBuilder req = get("/api/v1/listings");
		for (int i = 0; i < params.length; i += 2) {
			req.param(params[i], params[i + 1]);
		}
		String body = mvc.perform(req).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		return JsonPath.read(body, "$.data.items[*].regDate");
	}

	@Test
	@DisplayName("파라미터 없는 기존 호출은 전체를 최신순으로, total 과 함께")
	void noParamsKeepsPreviousBehavior() throws Exception {
		saveFour();
		assertThat(regDates()).containsExactly(A, B, C, D);
		mvc.perform(get("/api/v1/listings")).andExpect(jsonPath("$.data.total").value(4));
	}

	@Test
	@DisplayName("검색어는 공백으로 나눈 낱말이 모두 들어 있어야 하고 순서는 무관")
	void multipleWordsAllMustMatch() throws Exception {
		saveFour();
		assertThat(regDates("q", "48p catalyst")).containsExactly(C);
		assertThat(regDates("q", "R740  poweredge")).containsExactly(B);
		assertThat(regDates("q", "catalyst R740")).isEmpty();
		// 한글 IME 의 전각 공백도 낱말 구분
		assertThat(regDates("q", "48p　catalyst")).containsExactly(C);
	}

	@Test
	@DisplayName("검색어는 대소문자를 무시한다")
	void caseInsensitive() throws Exception {
		saveFour();
		assertThat(regDates("q", "lm324")).containsExactly(A);
	}

	@Test
	@DisplayName("field 로 검색 범위가 바뀐다 (name=상품명+상품번호, brand=제조사, all=셋 다)")
	void fieldScopes() throws Exception {
		saveFour();
		assertThat(regDates("field", "name", "q", "dell")).isEmpty();
		assertThat(regDates("field", "name", "q", "per7")).isEmpty();
		assertThat(regDates("field", "name", "q", "r740-4210")).containsExactly(B);
		assertThat(regDates("field", "brand", "q", "dell")).containsExactly(B);
		assertThat(regDates("field", "brand", "q", "PowerEdge")).isEmpty();
		assertThat(regDates("field", "all", "q", "Dell R740")).containsExactly(B);
	}

	@Test
	@DisplayName("검색어의 % _ 는 와일드카드가 아니라 글자 그대로")
	void likeWildcardsAreLiteral() throws Exception {
		saveFour();
		save("ELEC00010005", "20261001090005", "A_B 메모리 50%", null, "Samsung", 1000, 1, null);
		// 이스케이프하지 않으면 % 는 모든 문자열, _ 는 아무 한 글자와 맞아 5건 전부가 나온다
		assertThat(regDates("q", "%")).containsExactly("20261001090005");
		assertThat(regDates("q", "_")).containsExactly("20261001090005");
		assertThat(regDates("q", "\\")).isEmpty();
	}

	@Test
	@DisplayName("공백만 있는 검색어는 조건 없음")
	void blankQueryMeansNoCondition() throws Exception {
		saveFour();
		assertThat(regDates("q", "   ")).containsExactly(A, B, C, D);
	}

	@Test
	@DisplayName("거래상태: available 은 거래완료 제외, completed 는 거래완료만, all 은 전체")
	void statusFilter() throws Exception {
		saveFour();
		assertThat(regDates("status", "available")).containsExactly(A, B, C);
		assertThat(regDates("status", "completed")).containsExactly(D);
		assertThat(regDates("status", "all")).containsExactly(A, B, C, D);
	}

	@Test
	@DisplayName("표에 쓰는 칸: 최소 주문 수량·주문단위·카테고리 경로 이름이 내려온다")
	void itemHasTableColumns() throws Exception {
		productRepository.saveAndFlush(Product.builder().prodId("P-COL").majorCategory("P01").middleCategory("Q01").minorCategory("R001")
			.prodName("칸확인").prodBrand("Dell").regDate(A).build());
		listingRepository.saveAndFlush(Listing.builder().userId(userId).regDate(A).prodId("P-COL").tradeType("등록")
			.prodState("양호").salesUnitPrice(500).salesQuantity(30).minOrderQuantity(5).orderUnit(10)
			.stockQuantity(30).deliveryDate("2099-12-31").build());
		mvc.perform(get("/api/v1/listings"))
			.andExpect(jsonPath("$.data.items[0].minOrderQuantity").value(5))
			.andExpect(jsonPath("$.data.items[0].orderUnit").value(10))
			.andExpect(jsonPath("$.data.items[0].categoryPath").value("PC주요부품 > CPU/프로세서 > 인텔 CPU"));
	}

	@Test
	@DisplayName("가격 범위·재고·제공가능일(제공가능일 없는 매물은 제외)")
	void priceStockDelivery() throws Exception {
		saveFour();
		assertThat(regDates("minPrice", "320", "maxPrice", "1900000")).containsExactly(A, C);
		assertThat(regDates("minPrice", "1900001")).containsExactly(B, D);
		assertThat(regDates("maxPrice", "320")).containsExactly(A);
		assertThat(regDates("minStock", "10")).containsExactly(A, C);
		assertThat(regDates("deliveryBy", "2026-10-10")).containsExactly(A);
		assertThat(regDates("deliveryBy", "2026-12-31")).containsExactly(A, B, D);
	}

	@Test
	@DisplayName("total 은 페이지와 무관한 전체 개수")
	void totalIgnoresPaging() throws Exception {
		for (int i = 0; i < 21; i++) {
			save(String.format("ELEC0001%04d", i), String.format("202610010900%02d", i), "노트북 " + i, null, "삼성", 1000,
					1, null);
		}
		mvc.perform(get("/api/v1/listings").param("q", "노트북"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data.items.length()").value(20))
			.andExpect(jsonPath("$.data.total").value(21))
			.andExpect(jsonPath("$.data.nextCursor").isString());
	}

	@Test
	@DisplayName("필터를 건 채 다음 페이지를 받아도 중복·누락이 없다")
	void filteredCursorPagesHaveNoGapOrDuplicate() throws Exception {
		for (int i = 0; i < 25; i++) {
			save(String.format("ELEC0001%04d", i), String.format("202610010900%02d", i), "서버 " + i, null, "Dell",
					1000 + i, 1, null);
		}
		// 가격 필터에 걸리지 않는 매물 하나. 커서보다 오래돼서 2페이지 쿼리가 필터를 빠뜨리면 섞여 들어온다
		save("ELEC00019999", "20261001085900", "서버 비쌈", null, "Dell", 999_999, 1, null);

		String first = mvc.perform(get("/api/v1/listings").param("maxPrice", "2000")).andReturn().getResponse()
			.getContentAsString();
		String cursor = JsonPath.read(first, "$.data.nextCursor");
		String second = mvc.perform(get("/api/v1/listings").param("maxPrice", "2000").param("cursor", cursor)).andReturn()
			.getResponse().getContentAsString();

		List<String> all = new ArrayList<>(JsonPath.<List<String>>read(first, "$.data.items[*].regDate"));
		all.addAll(JsonPath.<List<String>>read(second, "$.data.items[*].regDate"));
		Set<String> unique = new HashSet<>(all);
		assertThat(all).hasSize(25);
		assertThat(unique).hasSize(25).doesNotContain("20261001085900");
		assertThat(JsonPath.<Object>read(second, "$.data.nextCursor")).isNull();
	}

	@Test
	@DisplayName("페이지 번호: 필터를 건 채 page=2·3 으로 바로 가도 중복·누락이 없고, 전체 건수·전체 페이지 수를 준다")
	void pageNumbersJumpWithFilter() throws Exception {
		for (int i = 0; i < 45; i++) {
			save(String.format("ELEC0002%04d", i), String.format("202610010900%02d", i), "서버 " + i, null, "Dell", 1000 + i, 1, null);
		}
		save("ELEC00029999", "20261001085900", "서버 비쌈", null, "Dell", 999_999, 1, null);

		List<String> all = new ArrayList<>();
		for (int p = 3; p >= 1; p--) {
			String body = mvc.perform(get("/api/v1/listings").param("maxPrice", "2000").param("page", String.valueOf(p)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.page").value(p))
				.andExpect(jsonPath("$.data.totalPages").value(3))
				.andExpect(jsonPath("$.data.total").value(45))
				.andReturn().getResponse().getContentAsString();
			all.addAll(JsonPath.<List<String>>read(body, "$.data.items[*].regDate"));
		}
		// 3, 2, 1 쪽을 거꾸로 받아도 합치면 45개가 겹침 없이 나온다 (비싼 매물은 필터로 빠짐)
		assertThat(all).hasSize(45).doesNotHaveDuplicates().doesNotContain("20261001085900");
		mvc.perform(get("/api/v1/listings").param("maxPrice", "2000").param("page", "3"))
			.andExpect(jsonPath("$.data.items.length()").value(5));
	}

	@Test
	@DisplayName("정렬: 단가 낮은/높은 순·제공가능일 빠른 순, 같은 값이면 최신 등록 먼저")
	void sortOrders() throws Exception {
		save("ELEC00030001", "20261001090001", "서버 1", null, "Dell", 3000, 5, "2099-03-01");
		save("ELEC00030002", "20261001090002", "서버 2", null, "Dell", 1000, 1, "2099-01-01");
		save("ELEC00030003", "20261001090003", "서버 3", null, "Dell", 3000, 9, "2099-02-01");
		save("ELEC00030004", "20261001090004", "서버 4", null, "Dell", 2000, 3, "2099-01-01");
		assertThat(sorted("latest")).containsExactly("20261001090004", "20261001090003", "20261001090002", "20261001090001");
		assertThat(sorted("priceAsc")).containsExactly("20261001090002", "20261001090004", "20261001090003", "20261001090001");
		assertThat(sorted("priceDesc")).containsExactly("20261001090003", "20261001090001", "20261001090004", "20261001090002");
		assertThat(sorted("deliveryAsc")).containsExactly("20261001090004", "20261001090002", "20261001090003", "20261001090001");
	}

	@Test
	@DisplayName("열 머리 정렬: 열마다 오름·내림, 같은 값이면 최신 등록 먼저, 비어 있는 값은 오름·내림 모두 맨 뒤 (2026-11-03)")
	void columnSortOrders() throws Exception {
		String r1 = "20261001090001", r2 = "20261001090002", r3 = "20261001090003", r4 = "20261001090004";
		save("ELEC00070001", r1, "다", null, "B", 1000, 5, "2099-03-01");
		save("ELEC00070002", r2, "가", null, "D", 1000, 1, "2099-01-01");
		save("ELEC00070003", r3, "라", null, "A", 1000, 9, "2099-02-01");
		save("ELEC00070004", r4, "나", null, "C", 1000, 3, "2099-01-15");
		// 상태·최소 주문 수량·주문단위는 매물 값, 카테고리는 상품 값
		String[] states = { "단순 개봉", "옛 글", "미개봉", "중고" };
		int[] minOrders = { 3, 1, 4, 2 };
		int[] units = { 10, 5, 20, 1 };
		String[] minors = { "R004", "R001", "R003", "R002" };
		String[] regs = { r1, r2, r3, r4 };
		for (int i = 0; i < 4; i++) {
			jdbc.update("update trd_prod_reg set prod_state = ?, min_order_quantity = ?, order_unit = ? where reg_date = ?", states[i], minOrders[i], units[i], regs[i]);
			jdbc.update("update trd_prod_master set minor_category = ? where prod_id = ?", minors[i], "ELEC0007000" + (i + 1));
		}
		assertThat(sorted("regDateAsc")).containsExactly(r1, r2, r3, r4);
		assertThat(sorted("nameAsc")).containsExactly(r2, r4, r1, r3);
		assertThat(sorted("nameDesc")).containsExactly(r3, r1, r4, r2);
		assertThat(sorted("brandAsc")).containsExactly(r3, r1, r4, r2);
		assertThat(sorted("brandDesc")).containsExactly(r2, r4, r1, r3);
		assertThat(sorted("stockAsc")).containsExactly(r2, r4, r1, r3);
		assertThat(sorted("stockDesc")).containsExactly(r3, r1, r4, r2);
		assertThat(sorted("stateAsc")).containsExactly(r3, r1, r4, r2);
		assertThat(sorted("stateDesc")).containsExactly(r4, r1, r3, r2);
		assertThat(sorted("categoryAsc")).containsExactly(r2, r4, r3, r1);
		assertThat(sorted("categoryDesc")).containsExactly(r1, r3, r4, r2);
		assertThat(sorted("minOrderAsc")).containsExactly(r2, r4, r1, r3);
		assertThat(sorted("minOrderDesc")).containsExactly(r3, r1, r4, r2);
		assertThat(sorted("orderUnitAsc")).containsExactly(r4, r2, r1, r3);
		assertThat(sorted("orderUnitDesc")).containsExactly(r3, r1, r2, r4);
		assertThat(sorted("deliveryAsc")).containsExactly(r2, r4, r3, r1);
		assertThat(sorted("deliveryDesc")).containsExactly(r1, r3, r4, r2);
		// 단가가 모두 같으면 최신 등록 먼저 (같은 값끼리의 끝맞춤)
		assertThat(sorted("priceAsc")).containsExactly(r4, r3, r2, r1);
		assertThat(sorted("priceDesc")).containsExactly(r4, r3, r2, r1);
		// 비어 있는 값은 오름·내림 모두 맨 뒤
		// (납기일은 필수라 비울 수 없다 — 비울 수 있는 최소 주문 수량·주문단위로)
		jdbc.update("update trd_prod_reg set min_order_quantity = null, order_unit = null where reg_date = ?", r2);
		assertThat(sorted("minOrderAsc")).last().isEqualTo(r2);
		assertThat(sorted("minOrderDesc")).last().isEqualTo(r2);
		assertThat(sorted("orderUnitAsc")).last().isEqualTo(r2);
		assertThat(sorted("orderUnitDesc")).last().isEqualTo(r2);
	}

	private List<String> sorted(String sort) throws Exception {
		String body = mvc.perform(get("/api/v1/listings").param("sort", sort).param("page", "1")).andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		return JsonPath.read(body, "$.data.items[*].regDate");
	}

	@Test
	@DisplayName("정렬: 페이지를 넘겨도 순서가 이어지고(단가 낮은 순 25건, 2페이지) 건수는 같다")
	void sortAcrossPages() throws Exception {
		for (int i = 1; i <= 25; i++) {
			save(String.format("ELEC0004%04d", i), String.format("202610011000%02d", i), "서버 " + i, null, "Dell", 100 * (26 - i), 1, null);
		}
		String body = mvc.perform(get("/api/v1/listings").param("sort", "priceAsc").param("page", "2")).andExpect(status().isOk())
			.andExpect(jsonPath("$.data.total").value(25))
			.andExpect(jsonPath("$.data.totalPages").value(2))
			.andExpect(jsonPath("$.data.items.length()").value(5))
			.andReturn().getResponse().getContentAsString();
		// 단가 = 100 × (26 - i) → 낮은 순 21~25번째는 2100~2500원
		assertThat(JsonPath.<List<Integer>>read(body, "$.data.items[*].salesUnitPrice")).containsExactly(2100, 2200, 2300, 2400, 2500);
	}

	@Test
	@DisplayName("정렬: 내 판매(mine)에서도 내 글만 정렬되고, 남의 싼 글은 끼지 않는다")
	void sortWithMine() throws Exception {
		save("ELEC00050001", "20261001110001", "서버 1", null, "Dell", 3000, 1, null);
		save("ELEC00050002", "20261001110002", "서버 2", null, "Dell", 2000, 1, null);
		saveOtherUsersListing("ELEC00050009", "20261001110009", "서버 남의 것");
		String body = mvc.perform(get("/api/v1/listings").param("mine", "true").param("status", "all").param("sort", "priceAsc").param("page", "1")
				.cookie(mine()))
			.andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(2)).andReturn().getResponse().getContentAsString();
		assertThat(JsonPath.<List<String>>read(body, "$.data.items[*].regDate")).containsExactly("20261001110002", "20261001110001");
	}

	@Test
	@DisplayName("정렬: 모르는 값은 400, 최신순이 아닌데 page 가 없으면 400 (커서는 최신순 전용)")
	void sortValidation() throws Exception {
		expectInvalid("sort", "sort", "bogusDesc");
		expectInvalid("sort", "sort", "nameAsc");
		expectInvalid("sort", "sort", "priceAsc");
		mvc.perform(get("/api/v1/listings").param("sort", "latest")).andExpect(status().isOk());
	}

	@Test
	@DisplayName("페이지 번호: 결과가 없어도 1페이지는 있고, 범위 밖·0·숫자 아님은 400")
	void pageNumberRange() throws Exception {
		mvc.perform(get("/api/v1/listings").param("q", "없는이름").param("page", "1"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data.totalPages").value(1))
			.andExpect(jsonPath("$.data.total").value(0));
		mvc.perform(get("/api/v1/listings").param("q", "없는이름").param("page", "2")).andExpect(status().isBadRequest());
		mvc.perform(get("/api/v1/listings").param("page", "0")).andExpect(status().isBadRequest());
		mvc.perform(get("/api/v1/listings").param("page", "abc")).andExpect(status().isBadRequest());
	}

	@Test
	@DisplayName("같은 등록일시의 다른 사용자 매물이 페이지 경계에 걸쳐도 다음 페이지에서 소실되지 않는다")
	void tiedRegDateAtPageBoundaryIsNotLost() throws Exception {
		// 19건으로 1페이지 대부분을 채우고, 같은 초에 등록한 3명 중 2명만 1페이지에 들어가게 한다
		for (int i = 1; i <= 19; i++) {
			save(String.format("ELEC0001%04d", i), String.format("202610010901%02d", i), "부품 " + i, null, "삼성", 1000, 1,
					null);
		}
		String tieDate = "20261001090100";
		productRepository.saveAndFlush(Product.builder().prodId("ELEC00019000").majorCategory("P01").middleCategory("Q01").minorCategory("R001").prodName("부품 동률")
			.prodBrand("삼성").regDate(tieDate).build());
		for (String loginId : List.of("searchtieb", "searchtiec")) {
			String other = users.saveAndFlush(User.builder().kind(UserKind.PERSONAL).loginId(loginId).passwordHash("$2a$12$hash")
				.nickname(loginId).email(loginId + "@example.com").name("김철수")
				.phone(loginId.equals("searchtieb") ? "01099998888" : "01077776666")
				.phoneHash(hasher.hash(loginId.equals("searchtieb") ? "01099998888" : "01077776666")).build()).getLoginId();
			listingRepository.saveAndFlush(Listing.builder().userId(other).regDate(tieDate).prodId("ELEC00019000")
				.tradeType("등록").prodState("양호").salesUnitPrice(1000).salesQuantity(1).minOrderQuantity(1).orderUnit(1)
				.deliveryDate("2026-12-31").build());
		}
		listingRepository.saveAndFlush(Listing.builder().userId(userId).regDate(tieDate).prodId("ELEC00019000")
			.tradeType("등록").prodState("양호").salesUnitPrice(1000).salesQuantity(1).minOrderQuantity(1).orderUnit(1)
			.deliveryDate("2026-12-31").build());

		String first = mvc.perform(get("/api/v1/listings")).andReturn().getResponse().getContentAsString();
		String second = mvc.perform(get("/api/v1/listings").param("cursor", JsonPath.<String>read(first, "$.data.nextCursor")))
			.andReturn().getResponse().getContentAsString();

		// 옛 "reg_date < cursor" 방식이면 동률 그룹의 세 번째 사용자가 영구히 사라진다
		List<String> tiedUsers = new ArrayList<>(JsonPath.<List<String>>read(first, "$.data.items[?(@.regDate == '" + tieDate + "')].userId"));
		tiedUsers.addAll(JsonPath.<List<String>>read(second, "$.data.items[?(@.regDate == '" + tieDate + "')].userId"));
		assertThat(tiedUsers).hasSize(3).doesNotHaveDuplicates();
	}

	@Test
	@DisplayName("검색 결과 한 줄은 프론트 ListingSearchItem 모양")
	void itemShape() throws Exception {
		saveFour();
		mvc.perform(get("/api/v1/listings").param("q", "LM324AD"))
			.andExpect(jsonPath("$.data.items[0].userId").value(jdbc.queryForObject("select uid from trd_user_info where user_id = ?", String.class, userId)))
			.andExpect(jsonPath("$.data.items[0].prodNo").value("LM324AD"))
			.andExpect(jsonPath("$.data.items[0].prodBrand").value("STMICROELECTRONICS"))
			.andExpect(jsonPath("$.data.items[0].category").value("P01-Q01-R001"))
			.andExpect(jsonPath("$.data.items[0].hasDataSheet").value(false))
			.andExpect(jsonPath("$.data.items[0].hasPhoto").value(false))
			.andExpect(jsonPath("$.data.items[0].stockQuantity").value(500))
			.andExpect(jsonPath("$.data.items[0].salesUnitPrice").value(320))
			.andExpect(jsonPath("$.data.items[0].deliveryDate").value("2026-10-08"))
			.andExpect(jsonPath("$.data.items[0].tradeStatus").value("available"));
	}

	@Test
	@DisplayName("상세 필터 형식 오류는 400 과 해당 필드")
	void detailFilterParamsAre400() throws Exception {
		expectInvalid("category", "category", "P01%");
		expectInvalid("category", "category", "P01-Q01-R001-S01");
		expectInvalid("state", "state", "new");
		expectInvalid("brand", "brand", "가".repeat(51));
		expectInvalid("minWarranty", "minWarranty", "1081");
		expectInvalid("coverage", "coverage", "대체");
		expectInvalid("has", "has", "datasheet,foo");
		expectInvalid("maxMinOrder", "maxMinOrder", "0");
	}

	@Test
	@DisplayName("카테고리는 고른 대·중·소 코드와 그 아래 전부 (P01 은 P01-Q01-R001 포함, P011 은 아님)")
	void categoryPrefix() throws Exception {
		saveFour();
		jdbc.update("update trd_prod_master set major_category = 'E01', middle_category = 'F01', minor_category = 'G001' where prod_id = 'ELEC00010002'");
		assertThat(regDates("category", "P01")).containsExactly(A, C, D);
		assertThat(regDates("category", "P01-Q01")).containsExactly(A, C, D);
		assertThat(regDates("category", "P01-Q01-R001")).containsExactly(A, C, D);
		assertThat(regDates("category", "E01")).containsExactly(B);
		assertThat(regDates("category", "P0")).isEmpty();
		assertThat(regDates("category", "P01-Q02")).isEmpty();
	}

	@Test
	@DisplayName("상품상태는 고른 상태 이상 — 목록 밖 옛 값은 안 걸린다")
	void stateAtLeast() throws Exception {
		saveFour();
		jdbc.update("update trd_prod_reg set prod_state = '미개봉' where reg_date = ?", A);
		jdbc.update("update trd_prod_reg set prod_state = '단순 개봉' where reg_date = ?", B);
		jdbc.update("update trd_prod_reg set prod_state = '중고' where reg_date = ?", C);
		assertThat(regDates("state", "sealed")).containsExactly(A);
		assertThat(regDates("state", "opened")).containsExactly(A, B);
	}

	@Test
	@DisplayName("제조년월일은 고른 연월 이후, 값 없는 매물 제외")
	void madeFrom() throws Exception {
		saveFour();
		jdbc.update("update trd_prod_reg set make_date = '20240301' where reg_date = ?", A);
		jdbc.update("update trd_prod_reg set make_date = '20250115' where reg_date = ?", B);
		jdbc.update("update trd_prod_reg set make_date = '20240229' where reg_date = ?", C);
		assertThat(regDates("madeFrom", "202403")).containsExactly(A, B);
		expectInvalid("madeFrom", "madeFrom", "2024-03");
		expectInvalid("madeFrom", "madeFrom", "202413");
	}

	@Test
	@DisplayName("사용기간 N개월 이하: 미개봉·단순 개봉은 0개월로 포함, 값 없는 중고 제외")
	void maxUse() throws Exception {
		saveFour();
		jdbc.update("update trd_prod_reg set prod_state = '미개봉' where reg_date = ?", A);
		jdbc.update("update trd_prod_reg set prod_state = '중고', used_month = 12 where reg_date = ?", B);
		jdbc.update("update trd_prod_reg set prod_state = '중고', used_month = 13 where reg_date = ?", C);
		jdbc.update("update trd_prod_reg set prod_state = '중고' where reg_date = ?", D);
		assertThat(regDates("maxUse", "12")).containsExactly(A, B);
		assertThat(regDates("maxUse", "0")).containsExactly(A);
		expectInvalid("maxUse", "maxUse", "601");
	}

	@Test
	@DisplayName("제조사는 부분 일치·대소문자 무시, % 는 글자 그대로")
	void brandContains() throws Exception {
		saveFour();
		assertThat(regDates("brand", "micro")).containsExactly(A);
		assertThat(regDates("brand", "DELL")).containsExactly(B);
		assertThat(regDates("brand", "%")).isEmpty();
	}

	@Test
	@DisplayName("보증기간 N일 이상, 불량지원 대체·환불, 최소주문 N개 이하")
	void warrantyCoverageMinOrder() throws Exception {
		saveFour();
		jdbc.update("update trd_prod_reg set warranty_period = 360, warranty_coverage = '대체' where reg_date = ?", A);
		jdbc.update("update trd_prod_reg set warranty_period = 90, warranty_coverage = '환불', min_order_quantity = 5 where reg_date = ?", B);
		assertThat(regDates("minWarranty", "90")).containsExactly(A, B);
		assertThat(regDates("minWarranty", "180")).containsExactly(A);
		assertThat(regDates("minWarranty", "0")).containsExactly(A, B, C, D);
		assertThat(regDates("coverage", "replace")).containsExactly(A);
		assertThat(regDates("coverage", "refund")).containsExactly(B);
		assertThat(regDates("maxMinOrder", "4")).containsExactly(A, C, D);
		assertThat(regDates("maxMinOrder", "5")).containsExactly(A, B, C, D);
	}

	@Test
	@DisplayName("자료 있음은 고른 것을 전부 가진 매물만 (매물 값 기준)")
	void hasFiles() throws Exception {
		saveFour();
		jdbc.update("update trd_prod_reg set prod_data_sheet = 'd.pdf', prod_photo_2 = 'p.jpg', test_report = 't.pdf' where reg_date = ?", A);
		jdbc.update("update trd_prod_reg set prod_data_sheet = 'd.pdf', certificate_of_authenticity = 'c.pdf', replace_prod = 'X' where reg_date = ?", B);
		// 상품마스터 파일은 보지 않는다
		jdbc.update("update trd_prod_master set prod_data_sheet = 'm.pdf' where prod_id = 'ELEC00010003'");
		assertThat(regDates("has", "datasheet")).containsExactly(A, B);
		assertThat(regDates("has", "datasheet,photo")).containsExactly(A);
		assertThat(regDates("has", "testReport")).containsExactly(A);
		assertThat(regDates("has", "certificate,replaceProd")).containsExactly(B);
	}

	@Test
	@DisplayName("사진·데이터시트 표시는 매물 값만 본다 — 상품마스터 파일은 다른 판매자의 것")
	void fileFlagsIgnoreProductMaster() throws Exception {
		saveFour();
		jdbc.update("update trd_prod_master set prod_image = 'p.jpg', prod_data_sheet = 'p.pdf' where prod_id = 'ELEC00010001'");
		mvc.perform(get("/api/v1/listings").param("q", "LM324AD"))
			.andExpect(jsonPath("$.data.items[0].hasDataSheet").value(false))
			.andExpect(jsonPath("$.data.items[0].hasPhoto").value(false))
			.andExpect(jsonPath("$.data.items[0].mainPhoto").doesNotExist());
	}

	@Test
	@DisplayName("매물에 사진이 있으면 mainPhoto 는 첫 번째 사진 키, 없으면 null")
	void mainPhotoIsFirstPhoto() throws Exception {
		saveFour();
		jdbc.update("update trd_prod_reg set prod_photo_1 = 'listings/photos/a.jpg', prod_photo_2 = 'listings/photos/b.jpg' where reg_date = ?", A);
		jdbc.update("update trd_prod_reg set prod_photo_2 = 'listings/photos/c.jpg' where reg_date = ?", B);
		mvc.perform(get("/api/v1/listings"))
			.andExpect(jsonPath("$.data.items[?(@.regDate=='" + A + "')].mainPhoto").value("listings/photos/a.jpg"))
			.andExpect(jsonPath("$.data.items[?(@.regDate=='" + B + "')].mainPhoto").value("listings/photos/c.jpg"))
			.andExpect(jsonPath("$.data.items[?(@.regDate=='" + A + "')].hasPhoto").value(true));
	}

}
