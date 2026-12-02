package com.company.market.listing.controller;

import com.company.market.TestUids;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.UUID;

import com.company.market.TestInfraConfiguration;
import com.company.market.common.auth.AuthCookies;
import com.company.market.common.auth.JwtProvider;
import com.company.market.common.crypto.PiiHasher;
import com.company.market.common.storage.UploadKind;
import com.company.market.listing.domain.Listing;
import com.company.market.listing.domain.Product;
import com.company.market.listing.repository.ListingRepository;
import com.company.market.listing.repository.ProductRepository;
import com.company.market.user.domain.User;
import com.company.market.user.domain.UserKind;
import com.company.market.user.repository.UserRepository;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 매물 직접입력 등록. 인증은 access_token 쿠키(JwtAuthenticationFilter 는 쿠키만 읽음 — Authorization 헤더는 안 봄) */
@Import(TestInfraConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ListingApiTest {

	static final byte[] JPG = { (byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 0x10, 'J', 'F', 'I', 'F', 0, 1 };

	static final byte[] PDF = "%PDF-1.7\n%test".getBytes(StandardCharsets.US_ASCII);

	static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

	@Autowired
	MockMvc mvc;

	@Autowired
	StringRedisTemplate redis;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	UserRepository users;

	@Autowired
	PiiHasher hasher;

	@Autowired
	JwtProvider jwtProvider;

	@Autowired
	ListingRepository listingRepository;

	@Autowired
	ProductRepository productRepository;

	Cookie authCookie;

	String userId;

	@BeforeEach
	void setUp() {
		jdbc.update("delete from trd_trade_info");
		jdbc.update("delete from trd_prod_reg");
		jdbc.update("delete from trd_prod_master");
		jdbc.update("delete from trd_user_info");

		User user = users.saveAndFlush(User.builder().kind(UserKind.PERSONAL).loginId("listingapitester")
			.passwordHash("$2a$12$hash").nickname("listingapitester").email("listingapitester@example.com")
			.name("홍길동").phone("01012345678").phoneHash(hasher.hash("01012345678")).build());
		userId = user.getLoginId();
		String token = jwtProvider.createAccessToken(userId);
		authCookie = new Cookie(AuthCookies.ACCESS, token);
	}

	/**
	 * 만든 매물·상품을 지우고 끝낸다. 남기면 같은 컨텍스트를 쓰는 다른 테스트(AuthApiTest 등)가 users 를 지울 때
	 * listings → users FK 에 걸려 실패한다 (테스트 실행 순서에 따라 드러남).
	 */
	@AfterEach
	void cleanUp() {
		jdbc.update("delete from trd_trade_info");
		jdbc.update("delete from trd_prod_reg");
		jdbc.update("delete from trd_prod_master");
	}

	@Test
	@DisplayName("직접입력으로 등록하면 없던 상품마스터가 자동 생성되고, 대표사진은 등록한 첫 사진이다")
	void createsListingAndAutoCreatesProduct() throws Exception {
		String p1 = uploaded(authCookie, UploadKind.LISTING_PHOTO);
		String p2 = uploaded(authCookie, UploadKind.LISTING_PHOTO);
		String prodId = "KP-" + LocalDate.now(SEOUL).getYear() + "-000001";

		mvc.perform(post("/api/v1/listings").cookie(authCookie).with(mainPhoto(authCookie))
				.contentType(MediaType.APPLICATION_JSON).content("""
					{"categoryCode":"P01-Q01-R001","prodName":"노트북 X","prodBrand":"삼성",
					 "tradeType":"등록","deliveryDate":"20991231","prodState":"미개봉","salesUnitPrice":500000,"salesQuantity":3,
					 "photos":["%s","%s"]}
					""".formatted(p1, p2)))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.ok").value(true))
			.andExpect(jsonPath("$.data.prodId").value(prodId))
			.andExpect(jsonPath("$.data.photos[0]").value(p1));

		assertThat(jdbc.queryForObject("select prod_image from trd_prod_master where prod_id = ?", String.class, prodId)).isEqualTo(p1);
	}

	@Test
	@DisplayName("제공가능일은 구분 문자·공백이 있어도 yyyyMMdd 8자리로 저장한다")
	void deliveryDateInputIsNormalized() throws Exception {
		String regDate = createListing(authCookie);
		for (String in : new String[] { "2098-12-31", "2098.12.31", "2098/12/31", " 2098-12-31 ", "20981231" }) {
			patchListing(regDate, "{\"deliveryDate\":\"%s\"}".formatted(in)).andExpect(status().isOk());
			assertThat(jdbc.queryForObject("select prov_date from trd_prod_reg where user_id = ? and reg_date = ?", String.class,
					userId, regDate)).as(in).isEqualTo("20981231");
		}
	}

	@Test
	@DisplayName("제공가능일 없이 등록하면 400 fields.deliveryDate — 정의서 NOT NULL (2026-10-27)")
	void deliveryDateRequiredOnCreate() throws Exception {
		mvc.perform(post("/api/v1/listings").cookie(authCookie).with(mainPhoto(authCookie))
				.contentType(MediaType.APPLICATION_JSON).content("""
					{"categoryCode":"P01-Q01-R001","prodName":"노트북 N","prodBrand":"삼성",
					 "tradeType":"등록","prodState":"미개봉","salesUnitPrice":1000,"salesQuantity":1}
					"""))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.fields.deliveryDate").value("제공가능일을 입력해 주세요."));
	}

	@Test
	@DisplayName("수정에서 제공가능일을 빈 값으로 보내면 400 fields.deliveryDate, 값은 그대로")
	void deliveryDateCannotBeClearedOnUpdate() throws Exception {
		String regDate = createListing(authCookie);
		patchListing(regDate, "{\"deliveryDate\":\"\"}").andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.fields.deliveryDate").value("제공가능일을 입력해 주세요."));
		assertThat(jdbc.queryForObject("select prov_date from trd_prod_reg where user_id = ? and reg_date = ?", String.class,
				userId, regDate)).isEqualTo("20991231");
	}

	@Test
	@DisplayName("가격이 10억을 넘으면 400 VALIDATION, fields.salesUnitPrice")
	void priceOverLimit() throws Exception {
		mvc.perform(post("/api/v1/listings").cookie(authCookie).with(mainPhoto(authCookie))
				.contentType(MediaType.APPLICATION_JSON).content("""
					{"categoryCode":"P01-Q01-R001","prodName":"노트북 Y","prodBrand":"삼성",
					 "tradeType":"등록","deliveryDate":"20991231","prodState":"미개봉","salesUnitPrice":2000000000,"salesQuantity":1}
					"""))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.fields.salesUnitPrice").isString());
	}

	@Test
	@DisplayName("로그인 없이 등록하면 401")
	void requiresAuth() throws Exception {
		mvc.perform(post("/api/v1/listings").contentType(MediaType.APPLICATION_JSON).content("{}"))
			.andExpect(status().isUnauthorized());
	}

	@Test
	@DisplayName("사진이 없으면(생략·빈 배열) 400 fields.photos, 4장 전부 채워도 된다")
	void photosBoundary() throws Exception {
		// 서로 다른 사용자로 호출 — 같은 사용자가 같은 초에 두 번 등록하면 (user_id, reg_date) 충돌로 409가 난다
		// (Persistable 도입 후 merge 가 아니라 실제 INSERT 충돌로 감지됨. 이 테스트의 관심사는 사진 개수 처리라
		// 시간 충돌 자체는 다른 테스트(listing.repository.*DoesNotSilentlyOverwrite)가 고정한다).
		for (String photos : new String[] { "", ",\"photos\":[]" }) {
			mvc.perform(post("/api/v1/listings").cookie(authCookie)
					.contentType(MediaType.APPLICATION_JSON).content("""
						{"categoryCode":"P01-Q01-R001","prodName":"노트북 Z1","prodBrand":"삼성",
						 "tradeType":"등록","deliveryDate":"20991231","prodState":"미개봉","salesUnitPrice":1000,"salesQuantity":1%s}
						""".formatted(photos)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.fields.photos").value("대표 사진을 올려 주세요."));
		}

		Cookie other = otherUserCookie();
		mvc.perform(post("/api/v1/listings").cookie(other).with(mainPhoto(other))
				.contentType(MediaType.APPLICATION_JSON).content("""
					{"categoryCode":"P01-Q01-R001","prodName":"노트북 Z2","prodBrand":"삼성",
					 "tradeType":"등록","deliveryDate":"20991231","prodState":"미개봉","salesUnitPrice":1000,"salesQuantity":1,
					 "photos":["%s","%s","%s","%s"]}
					""".formatted(uploaded(other, UploadKind.LISTING_PHOTO), uploaded(other, UploadKind.LISTING_PHOTO),
						uploaded(other, UploadKind.LISTING_PHOTO), uploaded(other, UploadKind.LISTING_PHOTO))))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.data.photos.length()").value(4));
	}

	@Test
	@DisplayName("사진이 4장을 넘거나 경로가 100자를 넘으면 400 VALIDATION, fields.photos")
	void photosOverLimit() throws Exception {
		mvc.perform(post("/api/v1/listings").cookie(authCookie).with(mainPhoto(authCookie))
				.contentType(MediaType.APPLICATION_JSON).content("""
					{"categoryCode":"P01-Q01-R001","prodName":"노트북 P1","prodBrand":"삼성",
					 "tradeType":"등록","deliveryDate":"20991231","prodState":"미개봉","salesUnitPrice":1000,"salesQuantity":1,
					 "photos":["a.jpg","b.jpg","c.jpg","d.jpg","e.jpg"]}
					"""))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.fields.photos").isString());

		String tooLong = "x".repeat(101) + ".jpg";
		mvc.perform(post("/api/v1/listings").cookie(authCookie).with(mainPhoto(authCookie))
				.contentType(MediaType.APPLICATION_JSON).content("""
					{"categoryCode":"P01-Q01-R001","prodName":"노트북 P2","prodBrand":"삼성",
					 "tradeType":"등록","deliveryDate":"20991231","prodState":"미개봉","salesUnitPrice":1000,"salesQuantity":1,
					 "photos":["%s"]}
					""".formatted(tooLong)))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.fields['photos[0]']").isString());
	}

	@Test
	@DisplayName("사진 경로가 빈 문자열·공백이면 400")
	void photosRejectsBlankElement() throws Exception {
		mvc.perform(post("/api/v1/listings").cookie(authCookie).with(mainPhoto(authCookie))
				.contentType(MediaType.APPLICATION_JSON).content("""
					{"categoryCode":"P01-Q01-R001","prodName":"노트북 P3","prodBrand":"삼성",
					 "tradeType":"등록","deliveryDate":"20991231","prodState":"미개봉","salesUnitPrice":1000,"salesQuantity":1,
					 "photos":["  "]}
					"""))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.fields['photos[0]']").isString());
	}

	@Test
	@DisplayName("최소주문량이 판매수량보다 크면 400 VALIDATION")
	void minOrderQuantityCannotExceedSalesQuantity() throws Exception {
		mvc.perform(post("/api/v1/listings").cookie(authCookie).with(mainPhoto(authCookie))
				.contentType(MediaType.APPLICATION_JSON).content("""
					{"categoryCode":"P01-Q01-R001","prodName":"노트북 P4","prodBrand":"삼성",
					 "tradeType":"등록","deliveryDate":"20991231","prodState":"미개봉","salesUnitPrice":1000,"salesQuantity":5,
					 "minOrderQuantity":10}
					"""))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.fields.minOrderQuantity").isString());
	}

	@Test
	@DisplayName("상품명·제조사 앞뒤 공백이 달라도 같은 상품으로 재사용한다")
	void productMatchingTrimsWhitespace() throws Exception {
		String prodId = "KP-" + LocalDate.now(SEOUL).getYear() + "-000001";

		mvc.perform(post("/api/v1/listings").cookie(authCookie).with(mainPhoto(authCookie))
				.contentType(MediaType.APPLICATION_JSON).content("""
					{"categoryCode":"P01-Q01-R001","prodName":"노트북 T","prodBrand":"삼성 ",
					 "tradeType":"등록","deliveryDate":"20991231","prodState":"미개봉","salesUnitPrice":1000,"salesQuantity":1}
					"""))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.data.prodId").value(prodId));

		mvc.perform(post("/api/v1/listings").cookie(otherUserCookie()).with(mainPhoto(otherUserCookie()))
				.contentType(MediaType.APPLICATION_JSON).content("""
					{"categoryCode":"P01-Q01-R001","prodName":" 노트북 T","prodBrand":"삼성",
					 "tradeType":"등록","deliveryDate":"20991231","prodState":"미개봉","salesUnitPrice":1000,"salesQuantity":1}
					"""))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.data.prodId").value(prodId));

		assertThat(jdbc.queryForObject("select count(*) from trd_prod_master", Integer.class)).isEqualTo(1);
	}

	@Test
	@DisplayName("등록한 매물을 상세 조회하면 그대로 나온다")
	void getReturnsCreatedListing() throws Exception {
		MvcResult created = mvc.perform(post("/api/v1/listings").cookie(authCookie).with(mainPhoto(authCookie))
				.contentType(MediaType.APPLICATION_JSON).content("""
					{"categoryCode":"P01-Q01-R001","prodName":"노트북 G","prodBrand":"삼성",
					 "tradeType":"등록","deliveryDate":"20991231","prodState":"미개봉","salesUnitPrice":1000,"salesQuantity":1}
					"""))
			.andExpect(status().isCreated()).andReturn();
		String regDate = created.getResponse().getContentAsString().replaceAll(".*\"regDate\":\"([^\"]+)\".*", "$1");

		mvc.perform(get("/api/v1/listings/" + uid(userId) + "/" + regDate))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data.prodName").value("노트북 G"))
			.andExpect(jsonPath("$.data.category").value("P01-Q01-R001"))
			.andExpect(jsonPath("$.data.categoryPath").value("PC주요부품 > CPU/프로세서 > 인텔 CPU"));
	}

	@Test
	@DisplayName("상세·목록의 판매자 키는 공개용 uid — 로그인 아이디를 주소에 넣으면 404 이고 비로그인 응답에 로그인 아이디가 없다 (2026-12-02)")
	void publicDetailUsesUidOnly() throws Exception {
		MvcResult created = mvc.perform(post("/api/v1/listings").cookie(authCookie).with(mainPhoto(authCookie))
				.contentType(MediaType.APPLICATION_JSON).content("""
					{"categoryCode":"P01-Q01-R001","prodName":"노트북 U","prodBrand":"삼성",
					 "tradeType":"등록","deliveryDate":"20991231","prodState":"미개봉","salesUnitPrice":1000,"salesQuantity":1}
					"""))
			.andExpect(status().isCreated()).andReturn();
		String regDate = created.getResponse().getContentAsString().replaceAll(".*\"regDate\":\"([^\"]+)\".*", "$1");

		// 비로그인 상세: uid 로 열리고 응답에 로그인 아이디가 없다
		String body = mvc.perform(get("/api/v1/listings/" + uid(userId) + "/" + regDate))
			.andExpect(status().isOk()).andExpect(jsonPath("$.data.userId").value(uid(userId)))
			.andReturn().getResponse().getContentAsString();
		assertThat(body).doesNotContain(userId);
		// 로그인 아이디로는 열리지 않는다 — 없는 uid 와 같은 404
		mvc.perform(get("/api/v1/listings/" + userId + "/" + regDate)).andExpect(status().isNotFound());
		mvc.perform(patch("/api/v1/listings/" + userId + "/" + regDate).cookie(authCookie).contentType(MediaType.APPLICATION_JSON)
				.content("{\"salesUnitPrice\":1200}")).andExpect(status().isNotFound());
		mvc.perform(delete("/api/v1/listings/" + userId + "/" + regDate).cookie(authCookie)).andExpect(status().isNotFound());
	}

	@Test
	@DisplayName("등록한 카테고리 경로는 상품마스터에 대·중·소 조각으로 저장된다 (2026-10-27 설계 PR 2)")
	void createStoresCategoryFragments() throws Exception {
		String regDate = createListing(authCookie);
		assertThat(jdbc.queryForMap("""
				select m.major_category, m.middle_category, m.minor_category from trd_prod_master m
				  join trd_prod_reg l on l.prod_id = m.prod_id where l.user_id = ? and l.reg_date = ?
				""", userId, regDate)).isEqualTo(Map.of("major_category", "P01", "middle_category", "Q01", "minor_category", "R001"));
	}

	@Test
	@DisplayName("부모가 안 맞는 경로(P01-Q02-R001)나 소분류가 아닌 코드(P01)로 등록하면 400 fields.categoryCode — 카테고리 마스터의 부모 관계로 확인")
	void createRejectsMismatchedCategoryPath() throws Exception {
		for (String code : new String[] { "P01-Q02-R001", "P01", "P01-Q01" }) {
			mvc.perform(post("/api/v1/listings").cookie(authCookie).with(mainPhoto(authCookie))
					.contentType(MediaType.APPLICATION_JSON).content("""
						{"categoryCode":"%s","prodName":"노트북 C2","prodBrand":"삼성",
						 "tradeType":"등록","deliveryDate":"20991231","prodState":"미개봉","salesUnitPrice":1000,"salesQuantity":1}
						""".formatted(code)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.fields.categoryCode").value("없는 카테고리 코드입니다."));
		}
	}

	@Test
	@DisplayName("등록하면 재고는 판매수량과 같다 — 요청에 stockQuantity 를 보내도 무시한다")
	void createSetsStockToSalesQuantity() throws Exception {
		mvc.perform(post("/api/v1/listings").cookie(authCookie).with(mainPhoto(authCookie))
				.contentType(MediaType.APPLICATION_JSON).content("""
					{"categoryCode":"P01-Q01-R001","prodName":"노트북 S","prodBrand":"삼성",
					 "tradeType":"등록","deliveryDate":"20991231","prodState":"미개봉","salesUnitPrice":1000,"salesQuantity":7,"stockQuantity":2}
					"""))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.data.stockQuantity").value(7));
	}

	@Test
	@DisplayName("등록 시 보낸 상품번호·사양정보·매물 데이터시트가 응답에 그대로 담긴다")
	void responseIncludesProductAndListingDetailFields() throws Exception {
		String sheet = uploaded(authCookie, UploadKind.LISTING_DATASHEET);

		mvc.perform(post("/api/v1/listings").cookie(authCookie).with(mainPhoto(authCookie))
				.contentType(MediaType.APPLICATION_JSON).content("""
					{"categoryCode":"P01-Q01-R001","prodName":"노트북 D","prodBrand":"삼성",
					 "prodNo":"MODEL-1","prodSpecInfo":"i7/16GB/512GB",
					 "tradeType":"등록","deliveryDate":"20991231","prodState":"미개봉","salesUnitPrice":1000,"salesQuantity":1,
					 "listingDataSheet":"%s"}
					""".formatted(sheet)))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.data.prodNo").value("MODEL-1"))
			.andExpect(jsonPath("$.data.prodSpecInfo").value("i7/16GB/512GB"))
			.andExpect(jsonPath("$.data.listingDataSheet").value(sheet));
	}

	@Test
	@DisplayName("업로드한 사진·데이터시트 키로 등록하면 저장되고 업로드 기록은 지워진다")
	void uploadedKeysAreSavedAndReleased() throws Exception {
		String p1 = uploaded(authCookie, UploadKind.LISTING_PHOTO);
		String p2 = uploaded(authCookie, UploadKind.LISTING_PHOTO);
		String sheet = uploaded(authCookie, UploadKind.LISTING_DATASHEET);

		mvc.perform(post("/api/v1/listings").cookie(authCookie).with(mainPhoto(authCookie))
				.contentType(MediaType.APPLICATION_JSON).content("""
					{"categoryCode":"P01-Q01-R001","prodName":"노트북 K1","prodBrand":"삼성",
					 "tradeType":"등록","deliveryDate":"20991231","prodState":"미개봉","salesUnitPrice":1000,"salesQuantity":1,
					 "photos":["%s","%s"],"listingDataSheet":"%s","productDataSheet":"%s"}
					""".formatted(p1, p2, sheet, sheet)))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.data.photos[0]").value(p1))
			.andExpect(jsonPath("$.data.photos[1]").value(p2))
			.andExpect(jsonPath("$.data.listingDataSheet").value(sheet));

		assertThat(redis.hasKey("upload:" + p1)).isFalse();
		assertThat(redis.hasKey("upload:" + p2)).isFalse();
		assertThat(redis.hasKey("upload:" + sheet)).isFalse();
	}

	@Test
	@DisplayName("다른 사용자가 올린 키로 등록하면 400 VALIDATION, fields.photos")
	void rejectsOthersUpload() throws Exception {
		String othersPhoto = uploaded(otherUserCookie(), UploadKind.LISTING_PHOTO);

		createWithPhoto(othersPhoto, "노트북 K2").andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("VALIDATION"))
			.andExpect(jsonPath("$.fields.photos").value("파일을 다시 올려 주세요."));
	}

	@Test
	@DisplayName("용도가 다른 키(사진 칸에 데이터시트 키)는 400, fields.photos")
	void rejectsWrongKind() throws Exception {
		createWithPhoto(uploaded(authCookie, UploadKind.LISTING_DATASHEET), "노트북 K3").andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.fields.photos").value("파일을 다시 올려 주세요."));
	}

	@Test
	@DisplayName("이미 등록에 쓴 키를 다시 쓰면 400")
	void rejectsReusedKey() throws Exception {
		String photo = uploaded(authCookie, UploadKind.LISTING_PHOTO);
		createWithPhoto(photo, "노트북 K4").andExpect(status().isCreated());

		createWithPhoto(photo, "노트북 K5").andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.fields.photos").value("파일을 다시 올려 주세요."));
	}

	@Test
	@DisplayName("업로드 기록이 없는 키(만료·조작)는 400")
	void rejectsUnrecordedKeys() throws Exception {
		String expired = uploaded(authCookie, UploadKind.LISTING_PHOTO);
		redis.delete("upload:" + expired);

		createWithPhoto(expired, "노트북 K6").andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.fields.photos").value("파일을 다시 올려 주세요."));
		// 100자 안의 경로 조작 (넘으면 Bean Validation 이 photos[0] 으로 먼저 막는다)
		createWithPhoto("public/listings/photos/../../x/2026/10/" + UUID.randomUUID() + ".jpg", "노트북 K7")
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.fields.photos").isString());
		createWithPhoto("p1.jpg", "노트북 K8").andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.fields.photos").isString());
	}

	@Test
	@DisplayName("수정할 때 이미 이 매물에 있는 사진 키는 다시 올리지 않아도 통과한다")
	void updateKeepsExistingKeys() throws Exception {
		String a = uploaded(authCookie, UploadKind.LISTING_PHOTO);
		String regDate = createWithPhoto(a, "노트북 K9").andExpect(status().isCreated()).andReturn().getResponse()
			.getContentAsString().replaceAll(".*\"regDate\":\"([^\"]+)\".*", "$1");
		String c = uploaded(authCookie, UploadKind.LISTING_PHOTO);

		patchListing(regDate, "{\"photos\":[\"%s\",\"%s\"]}".formatted(a, c)).andExpect(status().isOk())
			.andExpect(jsonPath("$.data.photos[0]").value(a))
			.andExpect(jsonPath("$.data.photos[1]").value(c));
		assertThat(redis.hasKey("upload:" + c)).isFalse();
	}

	@Test
	@DisplayName("수정으로 사진을 전부 빼면(photos: []) 400 fields.photos — 대표 사진 필수. 사진 없는 옛 매물은 [] 를 보내도 통과")
	void updateCannotRemoveAllPhotos() throws Exception {
		String regDate = createWithPhoto(uploaded(authCookie, UploadKind.LISTING_PHOTO), "노트북 K10")
			.andExpect(status().isCreated()).andReturn().getResponse()
			.getContentAsString().replaceAll(".*\"regDate\":\"([^\"]+)\".*", "$1");

		patchListing(regDate, "{\"photos\":[]}").andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.fields.photos").value("대표 사진을 올려 주세요."));

		jdbc.update("update trd_prod_reg set prod_photo_1 = null, prod_photo_2 = null, prod_photo_3 = null, prod_image_4 = null where user_id = ? and reg_date = ?",
				userId, regDate);
		patchListing(regDate, "{\"photos\":[]}").andExpect(status().isOk());
	}

	@Test
	@DisplayName("대체품 글은 앞뒤 공백을 자르고, 공백뿐이면 비운다")
	void replaceProdIsTrimmed() throws Exception {
		String regDate = createListing(authCookie);

		patchListing(regDate, "{\"replaceProd\":\"  동급품  \"}").andExpect(status().isOk())
			.andExpect(jsonPath("$.data.replaceProd").value("동급품"));
		patchListing(regDate, "{\"replaceProd\":\"   \"}").andExpect(status().isOk())
			.andExpect(jsonPath("$.data.replaceProd").value(org.hamcrest.Matchers.nullValue()));
	}

	@Test
	@DisplayName("수정에서 테스트리포트·정품인증서는 본인 업로드 키만 받고, 대체품은 글로 받는다")
	void updateChecksWarrantyFiles() throws Exception {
		String regDate = createListing(authCookie);
		String report = uploaded(authCookie, UploadKind.LISTING_TEST_REPORT);
		String cert = uploaded(authCookie, UploadKind.LISTING_CERTIFICATE);

		patchListing(regDate, "{\"testReport\":\"%s\",\"certificateOfAuthen\":\"%s\",\"replaceProd\":\"%s\"}"
			.formatted(report, cert, "동급 모델 K10-B 로 교환"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data.testReport").value(report))
			.andExpect(jsonPath("$.data.certificateOfAuthen").value(cert))
			.andExpect(jsonPath("$.data.replaceProd").value("동급 모델 K10-B 로 교환"));

		patchListing(regDate, "{\"testReport\":\"%s\"}".formatted(uploaded(authCookie, UploadKind.LISTING_PHOTO)))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.fields.testReport").value("파일을 다시 올려 주세요."));
	}

	@Test
	@DisplayName("수정에서 파일 칸에 빈 문자열을 보내면 그 칸을 비운다")
	void updateClearsFileFieldsWithEmptyString() throws Exception {
		String regDate = createListing(authCookie);
		String report = uploaded(authCookie, UploadKind.LISTING_TEST_REPORT);
		String sheet = uploaded(authCookie, UploadKind.LISTING_DATASHEET);
		patchListing(regDate, "{\"testReport\":\"%s\",\"listingDataSheet\":\"%s\"}".formatted(report, sheet))
			.andExpect(status().isOk());

		patchListing(regDate, "{\"testReport\":\"\",\"listingDataSheet\":\"\",\"certificateOfAuthen\":\"\",\"replaceProd\":\"\"}")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data.testReport").value(org.hamcrest.Matchers.nullValue()))
			.andExpect(jsonPath("$.data.listingDataSheet").value(org.hamcrest.Matchers.nullValue()));

		assertThat(jdbc.queryForObject("select test_report from trd_prod_reg where user_id = ? and reg_date = ?", String.class,
				userId, regDate)).isNull();
		assertThat(jdbc.queryForObject("select prod_data_sheet from trd_prod_reg where user_id = ? and reg_date = ?", String.class,
				userId, regDate)).isNull();
	}

	@Test
	@DisplayName("이름을 바꿔 생기는 새 마스터의 대체상품명은 옛 상품 값이 아니라 이 매물의 대체품")
	void renamedMasterTakesListingReplaceProd() throws Exception {
		createWithFields("노트북 R1", "\"replaceProd\":\"옛 대체품\"").andExpect(status().isCreated());
		String regDate = jdbc.queryForObject("select reg_date from trd_prod_reg where replace_prod = '옛 대체품'", String.class);

		patchListing(regDate, "{\"prodName\":\"노트북 R2\",\"replaceProd\":\"\"}").andExpect(status().isOk());

		assertThat(jdbc.queryForObject("select alter_prod_name from trd_prod_master where prod_name = '노트북 R2'", String.class)).isNull();
	}

	@Test
	@DisplayName("상품상태는 미개봉·단순 개봉·중고만 받는다")
	void prodStateFormat() throws Exception {
		String regDate = createListing(authCookie);
		for (String ok : new String[] { "미개봉", "단순 개봉" }) {
			patchListing(regDate, "{\"prodState\":\"%s\"}".formatted(ok)).andExpect(status().isOk());
		}
		patchListing(regDate, "{\"prodState\":\"중고\",\"usePeriod\":3}").andExpect(status().isOk());
		for (String bad : new String[] { "new", "신품", "신품대비 80~89%", "단순개봉" }) {
			patchListing(regDate, "{\"prodState\":\"%s\"}".formatted(bad)).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.fields.prodState").isString());
		}
		createWithFields("노트북 S1", "\"prodState\":\"양호\"").andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.fields.prodState").isString());
	}

	@Test
	@DisplayName("사용기간: 중고는 필수(0~600), 다른 상태는 보내면 400")
	void usePeriodRules() throws Exception {
		createWithFields("노트북 U1", "\"prodState\":\"중고\"").andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.fields.usePeriod").value("중고는 사용기간을 입력해 주세요."));
		createWithFields("노트북 U2", "\"prodState\":\"미개봉\",\"usePeriod\":1").andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.fields.usePeriod").value("사용기간은 중고일 때만 입력합니다."));
		for (int bad : new int[] { -1, 601 }) {
			createWithFields("노트북 U3", "\"prodState\":\"중고\",\"usePeriod\":%d".formatted(bad)).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.fields.usePeriod").value("사용기간은 0~600개월입니다."));
		}
		String regDate = createListing(authCookie);
		for (int ok : new int[] { 0, 600 }) {
			patchListing(regDate, "{\"prodState\":\"중고\",\"usePeriod\":%d}".formatted(ok)).andExpect(status().isOk())
				.andExpect(jsonPath("$.data.usePeriod").value(ok));
		}
		patchListing(regDate, "{\"prodState\":\"미개봉\"}").andExpect(status().isOk());
		assertThat(jdbc.queryForObject("select used_month from trd_prod_reg where user_id = ? and reg_date = ?", Integer.class,
				userId, regDate)).isNull();
	}

	@Test
	@DisplayName("사용기간이 빈 옛 중고 매물은 재고만 고쳐도 사용기간을 요구하고, 상태를 바꾸면 통과")
	void legacyUsedListingNeedsUsePeriod() throws Exception {
		String regDate = createListing(authCookie);
		jdbc.update("update trd_prod_reg set prod_state = '중고' where user_id = ? and reg_date = ?", userId, regDate);
		patchListing(regDate, "{\"stockQuantity\":1}").andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.fields.usePeriod").isString());
		patchListing(regDate, "{\"stockQuantity\":1,\"seenStockQuantity\":1,\"usePeriod\":14}").andExpect(status().isOk());
	}

	/** 재고 10(판매수량 10)인 매물 — 재고 수정 충돌 테스트용 */
	private String listingWithStock10() throws Exception {
		String regDate = createListing(authCookie);
		jdbc.update("update trd_prod_reg set sales_quantity = 10, stock_quantity = 10 where user_id = ? and reg_date = ?", userId, regDate);
		return regDate;
	}

	private int stockOf(String regDate) {
		return jdbc.queryForObject("select stock_quantity from trd_prod_reg where user_id = ? and reg_date = ?", Integer.class, userId, regDate);
	}

	@Test
	@DisplayName("재고를 고칠 때 본 재고가 지금과 다르면 409 — 재고는 그대로")
	void stockEditWithStaleSeenStockRejected() throws Exception {
		String regDate = listingWithStock10();
		// 수정 화면을 연 뒤 다른 구매자가 3개를 묶었다 (재고 10 → 7)
		jdbc.update("update trd_prod_reg set stock_quantity = 7 where user_id = ? and reg_date = ?", userId, regDate);
		patchListing(regDate, "{\"stockQuantity\":12,\"seenStockQuantity\":10}").andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("LISTING_STOCK_CHANGED"));
		assertThat(stockOf(regDate)).isEqualTo(7);
	}

	@Test
	@DisplayName("본 재고가 지금과 같으면 재고 수정이 된다")
	void stockEditWithSeenStockApplied() throws Exception {
		String regDate = listingWithStock10();
		patchListing(regDate, "{\"stockQuantity\":8,\"seenStockQuantity\":10}").andExpect(status().isOk())
			.andExpect(jsonPath("$.data.stockQuantity").value(8));
		assertThat(stockOf(regDate)).isEqualTo(8);
	}

	@Test
	@DisplayName("재고를 바꾸는데 본 재고가 없으면 409 — 안전한 쪽으로 거절")
	void stockEditWithoutSeenStockRejected() throws Exception {
		String regDate = listingWithStock10();
		patchListing(regDate, "{\"stockQuantity\":8}").andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("LISTING_STOCK_CHANGED"));
		assertThat(stockOf(regDate)).isEqualTo(10);
	}

	@Test
	@DisplayName("재고를 안 바꾼 수정은 본 재고 없이도 통과 — 재고가 바뀌어 있어도 건드리지 않는다")
	void editWithoutStockChangeIgnoresStock() throws Exception {
		String regDate = listingWithStock10();
		jdbc.update("update trd_prod_reg set stock_quantity = 7 where user_id = ? and reg_date = ?", userId, regDate);
		patchListing(regDate, "{\"salesUnitPrice\":600000}").andExpect(status().isOk());
		assertThat(stockOf(regDate)).isEqualTo(7);
	}

	@Test
	@DisplayName("제조년월일: 19800101 ~ 한국 날짜의 오늘, 실제 날짜만, 수정에서 빈 글자는 비우기")
	void makeDateRules() throws Exception {
		LocalDate today = LocalDate.now(ZoneId.of("Asia/Seoul"));
		DateTimeFormatter ymd = DateTimeFormatter.BASIC_ISO_DATE;
		for (String bad : new String[] { today.plusDays(1).format(ymd), "202403", "19791231", "20230229", "20241301", "2024-3-1" }) {
			createWithFields("노트북 Y1", "\"makeDate\":\"%s\"".formatted(bad)).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.fields.makeDate").isString());
		}
		String regDate = createListing(authCookie);
		for (String ok : new String[] { "19800101", "20240229", today.format(ymd) }) {
			patchListing(regDate, "{\"makeDate\":\"%s\"}".formatted(ok)).andExpect(status().isOk())
				.andExpect(jsonPath("$.data.makeDate").value(ok));
		}
		patchListing(regDate, "{\"makeDate\":\"\"}").andExpect(status().isOk()).andExpect(jsonPath("$.data.makeDate").doesNotExist());
	}

	@Test
	@DisplayName("제조일(2026-11-04 삭제): 옛 프론트가 prodMufcDate 를 보내도 400 이 아니라 무시하고, 같은 이름·제조사·분류번호면 다른 판매자와 같은 상품을 쓴다")
	void oldClientProdMufcDateIsIgnored() throws Exception {
		createWithFields("노트북 M", "\"prodMufcDate\":\"2099-99-99\"").andExpect(status().isCreated())
			.andExpect(jsonPath("$.data.mufcDate").doesNotExist());
		Cookie other = otherUserCookie();
		String otherReg = createProduct(other, "노트북 M", "삼성", null);

		assertThat(prodIdOf(userIdOf(other), otherReg))
			.isEqualTo(jdbc.queryForObject("select prod_id from trd_prod_reg where user_id = ?", String.class, userId));
	}

	@Test
	@DisplayName("제공가능일은 YYYY-MM-DD 실제 날짜만, 과거면 400")
	void deliveryDateRules() throws Exception {
		String today = LocalDate.now(SEOUL).toString();
		String yesterday = LocalDate.now(SEOUL).minusDays(1).toString();
		for (String bad : new String[] { "20261002", "20260230", yesterday }) {
			createWithFields("노트북 D-" + bad, "\"deliveryDate\":\"%s\"".formatted(bad)).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.fields.deliveryDate").isString());
		}
		createWithFields("노트북 D-ok", "\"deliveryDate\":\"%s\"".formatted(today)).andExpect(status().isCreated());
	}

	@Test
	@DisplayName("수정(PATCH)도 같은 상품상태·날짜 규칙을 적용한다")
	void updateAppliesSameRules() throws Exception {
		String regDate = createListing(authCookie);
		String yesterday = LocalDate.now(SEOUL).minusDays(1).toString();

		patchListing(regDate, "{\"prodState\":\"new\"}").andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.fields.prodState").isString());
		patchListing(regDate, "{\"deliveryDate\":\"%s\"}".formatted(yesterday)).andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.fields.deliveryDate").isString());
		patchListing(regDate, "{\"salesUnitPrice\":1}").andExpect(status().isOk());
	}

	@Test
	@DisplayName("수정에서 제공가능일을 이미 저장된 값 그대로 보내면 지난 날짜여도 통과한다 (수정 화면이 모든 칸을 다시 보낼 때)")
	void updateKeepsStoredPastDeliveryDate() throws Exception {
		String regDate = createListing(authCookie);
		jdbc.update("update trd_prod_reg set prov_date = '20200101' where user_id = ? and reg_date = ?", userId, regDate);

		patchListing(regDate, "{\"salesUnitPrice\":900,\"deliveryDate\":\"2020-01-01\"}").andExpect(status().isOk())
			.andExpect(jsonPath("$.data.salesUnitPrice").value(900));
	}

	@Test
	@DisplayName("옛 형식(yyyy-MM-dd)으로 저장된 지난 제공가능일도 그대로 다시 보내면 통과한다 (변환 마이그레이션 전 호환)")
	void updateKeepsLegacyHyphenPastDeliveryDate() throws Exception {
		String regDate = createListing(authCookie);
		jdbc.update("update trd_prod_reg set prov_date = '2020-01-01' where user_id = ? and reg_date = ?", userId, regDate);

		patchListing(regDate, "{\"salesUnitPrice\":900,\"deliveryDate\":\"2020-01-01\"}").andExpect(status().isOk());
	}

	@Test
	@DisplayName("같은 Idempotency-Key 로 다시 등록하면(응답 유실 후 재시도) 새로 만들지 않고 처음 매물을 돌려준다")
	void idempotentCreateReturnsFirstListing() throws Exception {
		String key = UUID.randomUUID().toString();
		String first = createIdempotent(key, "노트북 I1").andExpect(status().isCreated())
			.andReturn().getResponse().getContentAsString().replaceAll(".*\"regDate\":\"([^\"]+)\".*", "$1");

		createIdempotent(key, "노트북 I1").andExpect(status().isCreated())
			.andExpect(jsonPath("$.data.regDate").value(first))
			.andExpect(jsonPath("$.data.prodName").value("노트북 I1"));
		assertThat(listingRepository.count()).isEqualTo(1);
	}

	@Test
	@DisplayName("보증기간은 0(없음) 또는 14~1080일 — 등록·수정 같은 규칙")
	void warrantyPeriodRange() throws Exception {
		String regDate = createListing(authCookie);
		for (int ok : new int[] { 0, 14, 15, 365, 1080 }) {
			patchListing(regDate, "{\"warrantyPeriod\":%d}".formatted(ok)).andExpect(status().isOk());
		}
		createWithFields("노트북 W0", "\"warrantyPeriod\":13").andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.fields.warrantyPeriod").value("보증기간은 14~1080일로 입력해 주세요."));
		for (int bad : new int[] { -1, 1, 13, 1081 }) {
			patchListing(regDate, "{\"warrantyPeriod\":%d}".formatted(bad)).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.fields.warrantyPeriod").isString());
		}
	}

	@Test
	@DisplayName("이미 저장된 범위 밖 옛 보증 일수(7)를 그대로 보내면 통과한다 — 다른 칸 수정이 막히지 않게")
	void warrantyPeriodSameAsStoredPasses() throws Exception {
		String regDate = createListing(authCookie);
		jdbc.update("update trd_prod_reg set warranty_period = 7 where user_id = ? and reg_date = ?", userId, regDate);

		patchListing(regDate, "{\"warrantyPeriod\":7,\"salesUnitPrice\":900}").andExpect(status().isOk())
			.andExpect(jsonPath("$.data.warrantyPeriod").value(7));
	}

	@Test
	@DisplayName("등록에서 보증·대체품·서류를 한 번에 받는다 — 서류는 본인의 그 용도 업로드 키만")
	void createWithWarrantyAndDocs() throws Exception {
		String report = uploaded(authCookie, UploadKind.LISTING_TEST_REPORT);
		String cert = uploaded(authCookie, UploadKind.LISTING_CERTIFICATE);
		createWithFields("노트북 D1", ("\"warrantyPeriod\":90,\"warrantyCoverage\":\"대체\",\"replaceProd\":\"  동급 모델  \","
				+ "\"testReport\":\"%s\",\"certificateOfAuthen\":\"%s\"").formatted(report, cert))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.data.warrantyPeriod").value(90))
			.andExpect(jsonPath("$.data.warrantyCoverage").value("대체"))
			.andExpect(jsonPath("$.data.replaceProd").value("동급 모델"))
			.andExpect(jsonPath("$.data.testReport").value(report))
			.andExpect(jsonPath("$.data.certificateOfAuthen").value(cert))
			// 직접 입력한 새 상품은 대체품이 새 마스터의 대체상품명
			.andExpect(jsonPath("$.data.alterProdName").value("동급 모델"));
		createWithFields("노트북 D2", "\"testReport\":\"%s\"".formatted(uploaded(authCookie, UploadKind.LISTING_PHOTO)))
			.andExpect(status().isBadRequest()).andExpect(jsonPath("$.fields.testReport").isString());
		createWithFields("노트북 D3", "\"testReport\":\"%s\"".formatted(uploaded(otherUserCookie(), UploadKind.LISTING_TEST_REPORT)))
			.andExpect(status().isBadRequest()).andExpect(jsonPath("$.fields.testReport").isString());
	}

	@Test
	@DisplayName("대체품: 새 값은 40자까지, 40자를 넘는 저장된 값은 그대로면 통과, 매물에서 바꿔도 마스터는 그대로")
	void replaceProdLengthAndMasterUntouched() throws Exception {
		createWithFields("노트북 D4", "\"replaceProd\":\"%s\"".formatted("a".repeat(41))).andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.fields.replaceProd").isString());
		createWithFields("노트북 D5", "\"replaceProd\":\"원래 대체품\"").andExpect(status().isCreated());
		String prodId = jdbc.queryForObject("select prod_id from trd_prod_master where prod_name = '노트북 D5'", String.class);
		String regDate = jdbc.queryForObject("select reg_date from trd_prod_reg where prod_id = ?", String.class, prodId);

		patchListing(regDate, "{\"replaceProd\":\"바꾼 값\"}").andExpect(status().isOk());
		assertThat(jdbc.queryForObject("select alter_prod_name from trd_prod_master where prod_id = ?", String.class, prodId))
			.isEqualTo("원래 대체품");

		String old = "b".repeat(60);
		jdbc.update("update trd_prod_reg set replace_prod = ? where prod_id = ?", old, prodId);
		patchListing(regDate, "{\"replaceProd\":\"%s\",\"salesUnitPrice\":900}".formatted(old)).andExpect(status().isOk());
		patchListing(regDate, "{\"replaceProd\":\"%s\"}".formatted("c".repeat(41))).andExpect(status().isBadRequest());
	}

	@Test
	@DisplayName("같은 키의 첫 요청이 아직 처리 중이면 409 REQUEST_IN_PROGRESS")
	void idempotentCreateInProgress() throws Exception {
		String key = UUID.randomUUID().toString();
		redis.opsForValue().set("idem:listing-create:" + userId + ":" + key, "PENDING");

		createIdempotent(key, "노트북 I2").andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("REQUEST_IN_PROGRESS"));
		assertThat(listingRepository.count()).isZero();
	}

	@Test
	@DisplayName("키를 쓴 요청이 실패하면 키를 풀어, 고쳐서 같은 키로 다시 보내면 등록된다")
	void idempotencyKeyReleasedOnFailure() throws Exception {
		String key = UUID.randomUUID().toString();
		mvc.perform(post("/api/v1/listings").cookie(authCookie).with(mainPhoto(authCookie)).header("Idempotency-Key", key)
				.contentType(MediaType.APPLICATION_JSON).content("""
					{"categoryCode":"P01-Q01-R001","prodName":"노트북 I3","prodBrand":"삼성",
					 "tradeType":"등록","deliveryDate":"20991231","prodState":"미개봉","salesUnitPrice":1000,"salesQuantity":1,"minOrderQuantity":5}
					"""))
			.andExpect(status().isBadRequest());

		createIdempotent(key, "노트북 I3").andExpect(status().isCreated());
	}

	@Test
	@DisplayName("다른 사용자가 같은 키를 써도 서로 영향이 없다")
	void idempotencyKeyIsPerUser() throws Exception {
		String key = UUID.randomUUID().toString();
		createIdempotent(key, "노트북 I4").andExpect(status().isCreated());

		mvc.perform(post("/api/v1/listings").cookie(otherUserCookie()).with(mainPhoto(otherUserCookie())).header("Idempotency-Key", key)
				.contentType(MediaType.APPLICATION_JSON).content("""
					{"categoryCode":"P01-Q01-R001","prodName":"노트북 I5","prodBrand":"삼성",
					 "tradeType":"등록","deliveryDate":"20991231","prodState":"미개봉","salesUnitPrice":1000,"salesQuantity":1}
					"""))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.data.prodName").value("노트북 I5"));
	}

	@Test
	@DisplayName("Idempotency-Key 가 UUID 형식이 아니면 400 BAD_REQUEST")
	void rejectsMalformedIdempotencyKey() throws Exception {
		createIdempotent("not-a-uuid", "노트북 I6").andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("BAD_REQUEST"));
	}

	private ResultActions createIdempotent(String key, String prodName) throws Exception {
		return mvc.perform(post("/api/v1/listings").cookie(authCookie).with(mainPhoto(authCookie)).header("Idempotency-Key", key)
			.contentType(MediaType.APPLICATION_JSON).content("""
				{"categoryCode":"P01-Q01-R001","prodName":"%s","prodBrand":"삼성",
				 "tradeType":"등록","deliveryDate":"20991231","prodState":"미개봉","salesUnitPrice":1000,"salesQuantity":1}
				""".formatted(prodName)));
	}

	private ResultActions createWithFields(String prodName, String extraJson) throws Exception {
		return mvc.perform(post("/api/v1/listings").cookie(authCookie).with(mainPhoto(authCookie))
			.contentType(MediaType.APPLICATION_JSON).content("""
				{"categoryCode":"P01-Q01-R001","prodName":"%s","prodBrand":"삼성",
				 "tradeType":"등록","deliveryDate":"20991231","prodState":"미개봉","salesUnitPrice":1000,"salesQuantity":1,%s}
				""".formatted(prodName, extraJson)));
	}

	private ResultActions createWithPhoto(String photoKey, String prodName) throws Exception {
		return mvc.perform(post("/api/v1/listings").cookie(authCookie).with(mainPhoto(authCookie))
			.contentType(MediaType.APPLICATION_JSON).content("""
				{"categoryCode":"P01-Q01-R001","prodName":"%s","prodBrand":"삼성",
				 "tradeType":"등록","deliveryDate":"20991231","prodState":"미개봉","salesUnitPrice":1000,"salesQuantity":1,
				 "photos":["%s"]}
				""".formatted(prodName, photoKey)));
	}

	private ResultActions patchListing(String regDate, String json) throws Exception {
		return mvc.perform(patch("/api/v1/listings/" + uid(userId) + "/" + regDate).cookie(authCookie)
			.contentType(MediaType.APPLICATION_JSON).content(json));
	}

	/** 실제 업로드 API 로 올리고 키를 돌려준다 — 등록·수정은 본인이 올린 키만 받으므로 */
	private String uploaded(Cookie cookie, UploadKind kind) throws Exception {
		boolean photo = kind == UploadKind.LISTING_PHOTO;
		MockMultipartFile file = new MockMultipartFile("file", photo ? "a.jpg" : "a.pdf", "application/octet-stream",
				photo ? JPG : PDF);
		String body = mvc.perform(multipart("/api/v1/uploads").file(file).param("kind", kind.value()).cookie(cookie))
			.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
		return body.replaceAll(".*\"key\":\"([^\"]+)\".*", "$1");
	}

	@Test
	@DisplayName("존재하지 않는 매물 조회는 404 LISTING_NOT_FOUND")
	void getMissingIsNotFound() throws Exception {
		mvc.perform(get("/api/v1/listings/" + TestUids.random() + "/20260101000000"))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("LISTING_NOT_FOUND"));
	}

	// 상세 화면용 파생 필드 테스트는 등록 API 대신 repository 로 직접 만든다 — 등록 API 의 입력 규칙(파일 키 검사 등)이
	// 바뀌어도 응답 변환만 검증하게
	private void saveListing(String prodId, String regDate, Integer warrantyPeriod) {
		productRepository.saveAndFlush(Product.builder().prodId(prodId).majorCategory("P01").middleCategory("Q01").minorCategory("R001").prodName("상세 " + prodId)
			.prodBrand("삼성").prodDataSheet("p-sheet.pdf").prodPhoto1("p-photo.jpg")
			.regDate(regDate).build());
		listingRepository.saveAndFlush(Listing.builder().userId(userId).regDate(regDate).prodId(prodId).tradeType("등록")
			.prodState("양호").salesUnitPrice(1000).salesQuantity(1).minOrderQuantity(1).orderUnit(1).stockQuantity(1)
			.warrantyPeriod(warrantyPeriod).deliveryDate("20261231").build());
	}

	@Test
	@DisplayName("상세 응답에 카테고리·거래상태·보증기한이 담기고, 상품마스터의 사진·데이터시트는 담지 않는다")
	void detailIncludesDerivedFields() throws Exception {
		saveListing("ELEC00010101", "20261001091500", 30);

		mvc.perform(get("/api/v1/listings/" + uid(userId) + "/20261001091500"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data.category").value("P01-Q01-R001"))
			.andExpect(jsonPath("$.data.mufcDate").doesNotExist())
			// 상품마스터 파일은 처음 등록한 다른 판매자의 것이라 이 매물에 보이면 안 된다 (decisions.md 2026-10-02 매물 상세)
			.andExpect(jsonPath("$.data.productDataSheet").doesNotExist())
			.andExpect(jsonPath("$.data.productPhoto").doesNotExist())
			.andExpect(jsonPath("$.data.tradeStatus").value("available"))
			.andExpect(jsonPath("$.data.warrantyUntil").value("2026-10-31"));
	}

	@Test
	@DisplayName("거래완료일시가 있으면 tradeStatus 는 completed")
	void tradeStatusCompletedWhenExpired() throws Exception {
		saveListing("ELEC00010102", "20261001091500", null);
		jdbc.update("update trd_prod_reg set dt_expire = '20261002100000' where user_id = ? and reg_date = '20261001091500'", userId);

		mvc.perform(get("/api/v1/listings/" + uid(userId) + "/20261001091500"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data.tradeStatus").value("completed"));
	}

	@Test
	@DisplayName("보증기간이 없거나 0일이면 warrantyUntil 은 null")
	void warrantyUntilEdges() throws Exception {
		saveListing("ELEC00010106", "20261001091504", null);
		saveListing("ELEC00010107", "20261001091505", 0);

		mvc.perform(get("/api/v1/listings/" + uid(userId) + "/20261001091504"))
			.andExpect(jsonPath("$.data.warrantyUntil").value(nullValue()));
		mvc.perform(get("/api/v1/listings/" + uid(userId) + "/20261001091505"))
			.andExpect(jsonPath("$.data.warrantyUntil").value(nullValue()));
	}

	@Test
	@DisplayName("UUID 가 아닌 경로는 500 이 아니다")
	void malformedUserIdIsNot500() throws Exception {
		mvc.perform(get("/api/v1/listings/abc/20261001091500"))
			.andExpect(status().is4xxClientError());
	}

	@Test
	@DisplayName("형식이 깨진 커서는 500이 아니라 빈 목록/200으로 처리된다")
	void malformedCursorDoesNotCrash() throws Exception {
		mvc.perform(get("/api/v1/listings").param("cursor", "not-a-date"))
			.andExpect(status().isOk());
	}

	@Test
	@DisplayName("목록은 등록일시 내림차순, 21번째부터는 nextCursor로 다음 페이지")
	void listIsCursorPaginated() throws Exception {
		Product product = productRepository.saveAndFlush(Product.builder().prodId("ELEC00010001").majorCategory("P01").middleCategory("Q01").minorCategory("R001")
			.prodName("노트북 목록용").prodBrand("삼성").regDate("20260929120000").build());
		for (int i = 0; i < 21; i++) {
			String regDate = String.format("202609291200%02d", i);
			listingRepository.saveAndFlush(Listing.builder().userId(userId).regDate(regDate).prodId(product.getProdId())
				.tradeType("등록").prodState("new").salesUnitPrice(1000).salesQuantity(1)
				.minOrderQuantity(1).orderUnit(1).deliveryDate("20261231").build());
		}

		mvc.perform(get("/api/v1/listings"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data.items.length()").value(20))
			.andExpect(jsonPath("$.data.nextCursor").isString())
			.andExpect(jsonPath("$.data.items[0].regDate").value("202609291200" + String.format("%02d", 20)));
	}

	/**
	 * 대표 사진은 등록 필수라, 사진을 안 보내는 등록 요청 본문에 방금 올린 사진 1장을 넣는다.
	 * 사진을 직접 보내는 테스트(photos 가 있는 본문)는 그대로 둔다.
	 */
	private RequestPostProcessor mainPhoto(Cookie cookie) {
		return request -> {
			String body = new String(request.getContentAsByteArray(), java.nio.charset.StandardCharsets.UTF_8);
			if (body.contains("\"photos\"") || !body.startsWith("{") || body.length() < 3) {
				return request;
			}
			try {
				String key = uploaded(cookie, UploadKind.LISTING_PHOTO);
				request.setContent((body.substring(0, body.lastIndexOf('}')) + ",\"photos\":[\"" + key + "\"]}")
					.getBytes(java.nio.charset.StandardCharsets.UTF_8));
			}
			catch (Exception e) {
				throw new IllegalStateException(e);
			}
			return request;
		};
	}

	private String createListing(Cookie cookie) throws Exception {
		MvcResult created = mvc.perform(post("/api/v1/listings").cookie(cookie).with(mainPhoto(cookie))
				.contentType(MediaType.APPLICATION_JSON).content("""
					{"categoryCode":"P01-Q01-R001","prodName":"노트북 U","prodBrand":"삼성",
					 "tradeType":"등록","deliveryDate":"20991231","prodState":"미개봉","salesUnitPrice":500000,"salesQuantity":1}
					"""))
			.andExpect(status().isCreated()).andReturn();
		return created.getResponse().getContentAsString().replaceAll(".*\"regDate\":\"([^\"]+)\".*", "$1");
	}

	private Cookie otherCookie;

	/** 한 테스트 안에서 여러 번 불러도 같은 사용자 (mainPhoto 가 같은 요청에서 한 번 더 부른다) */
	private Cookie otherUserCookie() {
		if (otherCookie != null) {
			return otherCookie;
		}
		User other = users.saveAndFlush(User.builder().kind(UserKind.PERSONAL).loginId("listingapiother")
			.passwordHash("$2a$12$hash").nickname("listingapiother").email("listingapiother@example.com")
			.name("김철수").phone("01099998888").phoneHash(hasher.hash("01099998888")).build());
		return otherCookie = new Cookie(AuthCookies.ACCESS, jwtProvider.createAccessToken(other.getLoginId()));
	}

	@Test
	@DisplayName("본인 매물의 가격을 수정하면 반영된다")
	void ownerCanUpdate() throws Exception {
		String regDate = createListing(authCookie);

		mvc.perform(patch("/api/v1/listings/" + uid(userId) + "/" + regDate).cookie(authCookie)
				.contentType(MediaType.APPLICATION_JSON).content("{\"salesUnitPrice\":600000}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data.salesUnitPrice").value(600000));
	}

	@Test
	@DisplayName("다른 사용자의 매물을 수정하려 하면 403이고 실제로 바뀌지 않는다")
	void othersCannotUpdate() throws Exception {
		String regDate = createListing(authCookie);

		mvc.perform(patch("/api/v1/listings/" + uid(userId) + "/" + regDate).cookie(otherUserCookie())
				.contentType(MediaType.APPLICATION_JSON).content("{\"salesUnitPrice\":1}"))
			.andExpect(status().isForbidden());

		mvc.perform(get("/api/v1/listings/" + uid(userId) + "/" + regDate))
			.andExpect(jsonPath("$.data.salesUnitPrice").value(500000));
	}

	@Test
	@DisplayName("없는 카테고리 코드로 등록하면 400 fields.categoryCode")
	void createWithUnknownCategoryIsBadRequest() throws Exception {
		mvc.perform(post("/api/v1/listings").cookie(authCookie).with(mainPhoto(authCookie))
				.contentType(MediaType.APPLICATION_JSON).content("""
					{"categoryCode":"NOPE-CODE","prodName":"노트북 C1","prodBrand":"삼성",
					 "tradeType":"등록","deliveryDate":"20991231","prodState":"미개봉","salesUnitPrice":500000,"salesQuantity":1}
					"""))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.fields.categoryCode").value("없는 카테고리 코드입니다."));
	}

	@Test
	@DisplayName("없는 카테고리 코드로 수정해도 400 fields.categoryCode")
	void updateWithUnknownCategoryIsBadRequest() throws Exception {
		String regDate = createListing(authCookie);

		mvc.perform(patch("/api/v1/listings/" + uid(userId) + "/" + regDate).cookie(authCookie)
				.contentType(MediaType.APPLICATION_JSON).content("{\"categoryCode\":\"NOPE-CODE\"}"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.fields.categoryCode").value("없는 카테고리 코드입니다."));
	}

	@Test
	@DisplayName("카테고리 코드가 13자면 400 fields.categoryCode")
	void categoryCodeOver12IsBadRequest() throws Exception {
		mvc.perform(post("/api/v1/listings").cookie(authCookie).with(mainPhoto(authCookie))
				.contentType(MediaType.APPLICATION_JSON).content("""
					{"categoryCode":"P01-Q01-R001X","prodName":"노트북 C2","prodBrand":"삼성",
					 "tradeType":"등록","deliveryDate":"20991231","prodState":"미개봉","salesUnitPrice":500000,"salesQuantity":1}
					"""))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.fields.categoryCode").isString());
	}

	@Test
	@DisplayName("없는 매물을 수정하려 하면 404")
	void updateMissingIsNotFound() throws Exception {
		mvc.perform(patch("/api/v1/listings/" + TestUids.random() + "/20260101000000").cookie(authCookie)
				.contentType(MediaType.APPLICATION_JSON).content("{\"salesUnitPrice\":1}"))
			.andExpect(status().isNotFound());
	}

	@Test
	@DisplayName("로그인 없이 수정하면 401")
	void updateRequiresAuth() throws Exception {
		mvc.perform(patch("/api/v1/listings/" + TestUids.random() + "/20260101000000")
				.contentType(MediaType.APPLICATION_JSON).content("{}"))
			.andExpect(status().isUnauthorized());
	}

	@Test
	@DisplayName("가격이 10억을 넘는 수정은 400 VALIDATION, fields.salesUnitPrice — 실제로 바뀌지 않는다")
	void updateValidationFailureDoesNotChangeData() throws Exception {
		String regDate = createListing(authCookie);

		mvc.perform(patch("/api/v1/listings/" + uid(userId) + "/" + regDate).cookie(authCookie)
				.contentType(MediaType.APPLICATION_JSON).content("{\"salesUnitPrice\":2000000000}"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.fields.salesUnitPrice").isString());

		mvc.perform(get("/api/v1/listings/" + uid(userId) + "/" + regDate))
			.andExpect(jsonPath("$.data.salesUnitPrice").value(500000));
	}

	@Test
	@DisplayName("거래종류를 빈 문자열로 수정하려 하면 400 VALIDATION")
	void updateRejectsBlankTradeType() throws Exception {
		String regDate = createListing(authCookie);

		mvc.perform(patch("/api/v1/listings/" + uid(userId) + "/" + regDate).cookie(authCookie)
				.contentType(MediaType.APPLICATION_JSON).content("{\"tradeType\":\"   \"}"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.fields.tradeType").isString());
	}

	@Test
	@DisplayName("본인 매물을 삭제하면 204, 다시 조회하면 404")
	void ownerCanDelete() throws Exception {
		String regDate = createListing(authCookie);

		mvc.perform(delete("/api/v1/listings/" + uid(userId) + "/" + regDate).cookie(authCookie))
			.andExpect(status().isNoContent());
		mvc.perform(get("/api/v1/listings/" + uid(userId) + "/" + regDate)).andExpect(status().isNotFound());
	}

	@Test
	@DisplayName("다른 사용자의 매물을 삭제하려 하면 403이고 실제로 지워지지 않는다")
	void othersCannotDelete() throws Exception {
		String regDate = createListing(authCookie);

		mvc.perform(delete("/api/v1/listings/" + uid(userId) + "/" + regDate).cookie(otherUserCookie()))
			.andExpect(status().isForbidden());
		mvc.perform(get("/api/v1/listings/" + uid(userId) + "/" + regDate)).andExpect(status().isOk());
	}

	@Test
	@DisplayName("거래완료된 매물은 수정할 수 없다 — 409 LISTING_COMPLETED")
	void completedListingCannotBeUpdated() throws Exception {
		String regDate = createListing(authCookie);
		jdbc.update("update trd_prod_reg set stock_quantity = 0, dt_expire = '20261015120000' where user_id = ? and reg_date = ?",
				userId, regDate);

		mvc.perform(patch("/api/v1/listings/" + uid(userId) + "/" + regDate).cookie(authCookie)
				.contentType(MediaType.APPLICATION_JSON).content("{\"salesUnitPrice\":600000}"))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("LISTING_COMPLETED"));
	}

	@Test
	@DisplayName("견적요청·견적거절 행만 있는 매물은 삭제되고 견적 행도 같이 지워진다 (수락된 견적은 수량이 묶여 있어 삭제를 막는다 — QuoteApiTest)")
	void listingWithOnlyQuotesIsDeletedWithThem() throws Exception {
		String regDate = createListing(authCookie);
		String buyer = userIdOf(otherUserCookie());
		jdbc.update("""
				insert into trd_trade_info (user_id, trade_id, trade_type, seller_id, prod_reg_date, prod_id, order_unit_price,
					order_quantity, prov_date, req_deli_date, trade_stats)
				values (?, '26101510001', '견적조정', ?, ?, ?, 500000, 1, '2099-12-31', '2099-12-31', '견적거절')
				""", buyer, userId, regDate, prodIdOf(regDate));

		mvc.perform(delete("/api/v1/listings/" + uid(userId) + "/" + regDate).cookie(authCookie))
			.andExpect(status().isNoContent());
		assertThat(jdbc.queryForObject("select count(*) from trd_trade_info", Integer.class)).isZero();
	}

	@Test
	@DisplayName("거래가 있는 매물은 삭제할 수 없다 — 409 LISTING_HAS_TRADES, 매물은 남고 견적 행도 남는다")
	void listingWithTradeCannotBeDeleted() throws Exception {
		String regDate = createListing(authCookie);
		String buyer = userIdOf(otherUserCookie());
		jdbc.update("""
				insert into trd_trade_info (user_id, trade_id, trade_type, seller_id, prod_reg_date, prod_id, order_unit_price,
					order_quantity, prov_date, req_deli_date, trade_stats)
				values (?, '26101510001', '거래', ?, ?, ?, 500000, 1, '2099-12-31', '2099-12-31', '구매요청')
				""", buyer, userId, regDate, prodIdOf(regDate));
		jdbc.update("""
				insert into trd_trade_info (user_id, trade_id, trade_type, seller_id, prod_reg_date, prod_id, order_unit_price,
					order_quantity, prov_date, req_deli_date, trade_stats)
				values (?, '26101510002', '견적조정', ?, ?, ?, 500000, 1, '2099-12-31', '2099-12-31', '견적요청')
				""", buyer, userId, regDate, prodIdOf(regDate));

		mvc.perform(delete("/api/v1/listings/" + uid(userId) + "/" + regDate).cookie(authCookie))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("LISTING_HAS_TRADES"));
		mvc.perform(get("/api/v1/listings/" + uid(userId) + "/" + regDate)).andExpect(status().isOk());
		assertThat(jdbc.queryForObject("select count(*) from trd_trade_info", Integer.class)).isEqualTo(2);
	}

	@Test
	@DisplayName("구매 단계로 넘어간 견적 행(구매요청·구매확정)이 있는 매물은 삭제할 수 없다 — 견적 단계 행만 같이 지워진다")
	void listingWithPurchaseStageQuoteRowCannotBeDeleted() throws Exception {
		String regDate = createListing(authCookie);
		String buyer = userIdOf(otherUserCookie());
		jdbc.update("""
				insert into trd_trade_info (user_id, trade_id, trade_type, seller_id, prod_reg_date, prod_id, order_unit_price,
					order_quantity, prov_date, req_deli_date, trade_stats)
				values (?, '26101510003', '견적조정', ?, ?, ?, 500000, 1, '2099-12-31', '2099-12-31', '구매요청')
				""", buyer, userId, regDate, prodIdOf(regDate));

		mvc.perform(delete("/api/v1/listings/" + uid(userId) + "/" + regDate).cookie(authCookie))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("LISTING_HAS_TRADES"));
		assertThat(jdbc.queryForObject("select count(*) from trd_trade_info", Integer.class)).isEqualTo(1);
	}

	// ---- 거래 중인 매물의 상품·조건 잠금 (2026-12-02) ----

	/** 그 매물을 가리키는 거래 행 하나 (구매자 = 다른 사용자) */
	private void insertTrade(String tradeId, String tradeType, String stats, String regDate) {
		jdbc.update("""
				insert into trd_trade_info (user_id, trade_id, trade_type, seller_id, prod_reg_date, prod_id, order_unit_price,
					order_quantity, prov_date, req_deli_date, trade_stats)
				values (?, ?, ?, ?, ?, ?, 500000, 1, '2099-12-31', '2099-12-31', ?)
				""", userIdOf(otherUserCookie()), tradeId, tradeType, userId, regDate, prodIdOf(regDate), stats);
	}

	@Test
	@DisplayName("구매요청·수락된 견적·구매확정이 있으면 상품 이름·제조사를 바꿀 수 없다 — 409, 매물과 거래 행의 상품 그대로")
	void productLockedByPurchaseStageTrades() throws Exception {
		String regDate = createListing(authCookie);
		String prodId = prodIdOf(regDate);
		String[][] locking = { { "거래", "구매요청" }, { "견적조정", "견적수락" }, { "거래", "구매확정" } };
		for (String[] row : locking) {
			insertTrade("26120210001", row[0], row[1], regDate);
			patchListing(regDate, "{\"prodName\":\"바꾼 상품 이름\",\"prodBrand\":\"삼성\"}").andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("LISTING_PRODUCT_LOCKED"));
			assertThat(prodIdOf(regDate)).as(row[1]).isEqualTo(prodId);
			assertThat(jdbc.queryForObject("select prod_id from trd_trade_info where trade_id = '26120210001'", String.class)).isEqualTo(prodId);
			jdbc.update("delete from trd_trade_info");
		}
	}

	@Test
	@DisplayName("견적요청·장바구니·비교용만 있으면 상품을 바꿀 수 있고 그 행들도 새 상품을 따라간다")
	void productChangeAllowedWithoutPurchaseStageTrades() throws Exception {
		String regDate = createListing(authCookie);
		insertTrade("26120210002", "견적조정", "견적요청", regDate);
		insertTrade("26120210003", "구매검토", "장바구니", regDate);
		insertTrade("26120210004", "구매검토", "비교용", regDate);
		patchListing(regDate, "{\"prodName\":\"바꾼 상품 이름\",\"prodBrand\":\"삼성\"}").andExpect(status().isOk());
		String changed = prodIdOf(regDate);
		assertThat(jdbc.queryForList("select distinct prod_id from trd_trade_info", String.class)).containsExactly(changed);
	}

	@Test
	@DisplayName("같은 이름·제조사를 다시 보내 상품이 안 바뀌면 구매확정이 있어도 통과한다")
	void sameProductResendPassesEvenWithConfirmedTrade() throws Exception {
		String regDate = createListing(authCookie);
		insertTrade("26120210005", "거래", "구매확정", regDate);
		patchListing(regDate, "{\"prodName\":\"노트북 U\",\"prodBrand\":\"삼성\"}").andExpect(status().isOk());
	}

	@Test
	@DisplayName("구매요청이나 수락된 견적이 있으면 상품 상태·제공가능일을 바꿀 수 없다 — 409 LISTING_TERMS_LOCKED")
	void termsLockedByPurchaseRequestOrAcceptedQuote() throws Exception {
		String regDate = createListing(authCookie);
		String[][] locking = { { "거래", "구매요청" }, { "견적조정", "견적수락" } };
		for (String[] row : locking) {
			insertTrade("26120210006", row[0], row[1], regDate);
			patchListing(regDate, "{\"prodState\":\"단순 개봉\"}").andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("LISTING_TERMS_LOCKED"));
			patchListing(regDate, "{\"deliveryDate\":\"20991230\"}").andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("LISTING_TERMS_LOCKED"));
			jdbc.update("delete from trd_trade_info");
		}
		assertThat(jdbc.queryForObject("select prod_state from trd_prod_reg where reg_date = ?", String.class, regDate)).isEqualTo("미개봉");
	}

	@Test
	@DisplayName("대기 견적만 있으면 상품 상태·제공가능일을 바꿀 수 있고, 거래가 있어도 단가·설명·같은 값 재전송은 바꿀 수 있다")
	void termsFreeWithPendingQuoteAndOtherFieldsFreeWithTrades() throws Exception {
		String regDate = createListing(authCookie);
		insertTrade("26120210007", "견적조정", "견적요청", regDate);
		patchListing(regDate, "{\"prodState\":\"단순 개봉\",\"deliveryDate\":\"20991230\"}").andExpect(status().isOk());
		jdbc.update("delete from trd_trade_info");

		insertTrade("26120210008", "거래", "구매요청", regDate);
		patchListing(regDate, "{\"salesUnitPrice\":600000,\"description\":\"설명 바꿈\"}").andExpect(status().isOk());
		patchListing(regDate, "{\"prodState\":\"단순 개봉\",\"deliveryDate\":\"20991230\"}").andExpect(status().isOk());
	}

	@Test
	@DisplayName("없는 매물을 삭제하려 하면 404")
	void deleteMissingIsNotFound() throws Exception {
		mvc.perform(delete("/api/v1/listings/" + TestUids.random() + "/20260101000000").cookie(authCookie))
			.andExpect(status().isNotFound());
	}

	@Test
	@DisplayName("로그인 없이 삭제하면 401")
	void deleteRequiresAuth() throws Exception {
		mvc.perform(delete("/api/v1/listings/" + TestUids.random() + "/20260101000000"))
			.andExpect(status().isUnauthorized());
	}


	// ---- 상품 칸 수정 (스펙 2026-10-06-my-listings "상품 칸 규칙") ----

	private String createProduct(Cookie cookie, String name, String brand, String prodNo) throws Exception {
		MvcResult created = mvc.perform(post("/api/v1/listings").cookie(cookie).with(mainPhoto(cookie))
				.contentType(MediaType.APPLICATION_JSON).content("""
					{"categoryCode":"P01-Q01-R001","prodName":"%s","prodBrand":"%s","prodNo":%s,
					 "tradeType":"등록","deliveryDate":"20991231","prodState":"미개봉","salesUnitPrice":500000,"salesQuantity":1}
					""".formatted(name, brand, prodNo == null ? "null" : "\"" + prodNo + "\"")))
			.andExpect(status().isCreated()).andReturn();
		return created.getResponse().getContentAsString().replaceAll(".*\"regDate\":\"([^\"]+)\".*", "$1");
	}

	private String prodIdOf(String owner, String regDate) {
		return jdbc.queryForObject("select prod_id from trd_prod_reg where user_id = ? and reg_date = ?", String.class, owner, regDate);
	}

	private String prodIdOf(String regDate) {
		return jdbc.queryForObject("select prod_id from trd_prod_reg where user_id = ? and reg_date = ?", String.class, userId,
				regDate);
	}

	private String userIdOf(Cookie cookie) {
		return cookie == authCookie ? "listingapitester" : "listingapiother";
	}

	@Test
	@DisplayName("상품명을 바꾸면 그 이름의 기존 상품으로 옮기고 응답은 그 상품 값 — 옛 상품과 남의 매물은 그대로")
	void changingNameRelinksToExistingProduct() throws Exception {
		Cookie other = otherUserCookie();
		String otherReg = createProduct(other, "R750", "삼성", "R750-X");
		String mine = createProduct(authCookie, "노트북 U", "삼성", null);
		String before = prodIdOf(userId, mine);
		String target = prodIdOf(userIdOf(other), otherReg);

		patchListing(mine, "{\"prodName\":\"R750\"}")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data.prodId").value(target))
			.andExpect(jsonPath("$.data.prodNo").value("R750-X"));

		assertThat(prodIdOf(userId, mine)).isEqualTo(target);
		assertThat(prodIdOf(userIdOf(other), otherReg)).isEqualTo(target);
		assertThat(jdbc.queryForObject("select count(*) from trd_prod_master where prod_id = ?", Integer.class, before)).isEqualTo(1);
		assertThat(jdbc.queryForObject("select count(*) from trd_prod_master", Integer.class)).isEqualTo(2);
	}

	@Test
	@DisplayName("없는 이름이면 보낸 값으로 새 상품을 만들고 이 매물만 옮긴다 — 같은 상품을 쓰던 남의 매물은 그대로")
	void changingNameCreatesNewProductOnlyForThisListing() throws Exception {
		Cookie other = otherUserCookie();
		String otherReg = createProduct(other, "노트북 U", "삼성", null);
		String mine = createProduct(authCookie, "노트북 U", "삼성", null);
		String shared = prodIdOf(userId, mine);

		patchListing(mine, "{\"prodName\":\" 완전 새 상품 \",\"prodNo\":\"NEW-1\"}")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data.prodName").value("완전 새 상품"))
			.andExpect(jsonPath("$.data.prodNo").value("NEW-1"));

		assertThat(prodIdOf(userId, mine)).isNotEqualTo(shared);
		assertThat(prodIdOf(userIdOf(other), otherReg)).isEqualTo(shared);
		assertThat(jdbc.queryForObject("select prod_name from trd_prod_master where prod_id = ?", String.class, shared)).isEqualTo("노트북 U");
	}

	@Test
	@DisplayName("이름·제조사 그대로 번호만 바꾸면 — 이 매물만 쓰는 상품이면 상품마스터를 고친다")
	void editingProductFieldsWhenNotShared() throws Exception {
		String mine = createProduct(authCookie, "노트북 U", "삼성", null);

		patchListing(mine, "{\"prodNo\":\"N-1\",\"prodSpecInfo\":\"16GB\"}")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data.prodNo").value("N-1"));

		assertThat(jdbc.queryForObject("select prod_part_no from trd_prod_master where prod_id = ?", String.class, prodIdOf(userId, mine))).isEqualTo("N-1");
		assertThat(jdbc.queryForObject("select prod_spec_info from trd_prod_master where prod_id = ?", String.class, prodIdOf(userId, mine))).isEqualTo("16GB");
	}

	@Test
	@DisplayName("이름·제조사 그대로 번호만 바꾸는데 다른 매물도 그 상품을 쓰면 422 PRODUCT_SHARED, fields.prodNo")
	void editingSharedProductFieldsIsRejected() throws Exception {
		createProduct(otherUserCookie(), "노트북 U", "삼성", "OLD");
		String mine = createProduct(authCookie, "노트북 U", "삼성", null);

		patchListing(mine, "{\"prodNo\":\"N-2\"}")
			.andExpect(status().isUnprocessableEntity())
			.andExpect(jsonPath("$.code").value("PRODUCT_SHARED"))
			.andExpect(jsonPath("$.fields.prodNo").isString());

		assertThat(jdbc.queryForObject("select prod_part_no from trd_prod_master where prod_id = ?", String.class, prodIdOf(userId, mine))).isEqualTo("OLD");
	}

	// ---- 상품마스터 새 칸·네 값 재사용 (2026-10-27 설계 PR 2) ----

	@Test
	@DisplayName("제조사는 40자까지 — 41자면 400 fields.prodBrand")
	void brandOver40Rejected() throws Exception {
		for (int length : new int[] { 41, 40 }) {
			ResultActions result = mvc.perform(post("/api/v1/listings").cookie(authCookie).with(mainPhoto(authCookie))
				.contentType(MediaType.APPLICATION_JSON).content("""
					{"categoryCode":"P01-Q01-R001","prodName":"노트북 B%d","prodBrand":"%s",
					 "tradeType":"등록","deliveryDate":"20991231","prodState":"미개봉","salesUnitPrice":1000,"salesQuantity":1}
					""".formatted(length, "가".repeat(length))));
			if (length == 41) {
				result.andExpect(status().isBadRequest()).andExpect(jsonPath("$.fields.prodBrand").isString());
			}
			else {
				result.andExpect(status().isCreated());
			}
		}
	}

	@Test
	@DisplayName("보증년수는 개월 수를 목록(3·6·…·60)에서 — 4·0·63 은 400, 3·60 은 등록")
	void usefulLifeFromList() throws Exception {
		for (int bad : new int[] { 4, 0, 63 }) {
			createWithFields("노트북 L" + bad, "\"prodUsefulLife\":" + bad).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.fields.prodUsefulLife").value("보증년수는 목록에서 고른 값이어야 합니다."));
		}
		createWithFields("노트북 L3", "\"prodUsefulLife\":3").andExpect(status().isCreated());
		// 같은 사용자 같은 초 등록은 409 라 끝값은 다른 사용자로 (안 보낸 경우는 다른 등록 테스트 전부)
		Cookie other = otherUserCookie();
		mvc.perform(post("/api/v1/listings").cookie(other).with(mainPhoto(other))
				.contentType(MediaType.APPLICATION_JSON).content("""
					{"categoryCode":"P01-Q01-R001","prodName":"노트북 L60","prodBrand":"삼성","prodUsefulLife":60,
					 "tradeType":"등록","deliveryDate":"20991231","prodState":"미개봉","salesUnitPrice":1000,"salesQuantity":1}
					"""))
			.andExpect(status().isCreated());
	}

	@Test
	@DisplayName("직접 입력한 새 칸 4개는 상세 응답에 나온다")
	void detailHasNewProductFields() throws Exception {
		MvcResult created = createWithFields("노트북 D1",
				"\"prodClassNo\":\"43211503\",\"prodUsefulLife\":24,\"warrantyMethod\":\"제조사 보증\",\"alterProdName\":\"노트북 D2\"")
			.andExpect(status().isCreated()).andReturn();
		String regDate = created.getResponse().getContentAsString().replaceAll(".*\"regDate\":\"([^\"]+)\".*", "$1");

		mvc.perform(get("/api/v1/listings/" + uid(userId) + "/" + regDate))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data.prodClassNo").value("43211503"))
			.andExpect(jsonPath("$.data.prodUsefulLife").value(24))
			.andExpect(jsonPath("$.data.warrantyMethod").value("제조사 보증"))
			.andExpect(jsonPath("$.data.alterProdName").value("노트북 D2"));
	}

	@Test
	@DisplayName("마스터를 고르면 요청의 새 칸 4개도 무시하고 마스터 값")
	void pickedMasterIgnoresRequestProductFields() throws Exception {
		productRepository.saveAndFlush(Product.builder().prodId("KP-2026-900007").majorCategory("P01").middleCategory("Q01")
			.minorCategory("R001").prodName("마스터 N").prodBrand("마스터사").prodClassNo("M-CLS").prodUsefulLife(36)
			.warrantyMethod("마스터 보증").alterProdName("마스터 대체").prodPhoto1("public/listings/photos/2026/10/m.jpg")
			.regDate("20261014120000").build());

		mvc.perform(post("/api/v1/listings").cookie(authCookie)
				.contentType(MediaType.APPLICATION_JSON).content("""
					{"prodId":"KP-2026-900007","prodClassNo":"X","prodUsefulLife":3,"warrantyMethod":"W","alterProdName":"A",
					 "tradeType":"등록","deliveryDate":"20991231","prodState":"미개봉","salesUnitPrice":1000,"salesQuantity":1}
					"""))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.data.prodId").value("KP-2026-900007"))
			.andExpect(jsonPath("$.data.prodClassNo").value("M-CLS"))
			.andExpect(jsonPath("$.data.prodUsefulLife").value(36))
			.andExpect(jsonPath("$.data.warrantyMethod").value("마스터 보증"))
			.andExpect(jsonPath("$.data.alterProdName").value("마스터 대체"));
	}

	@Test
	@DisplayName("제조일(2026-11-04 삭제): prodMufcDate 만 보내는 옛 수정 요청은 200 이고 아무것도 안 옮긴다")
	void patchWithOnlyMufcDateChangesNothing() throws Exception {
		String mine = createProduct(authCookie, "노트북 U", "삼성", null);
		String before = prodIdOf(userId, mine);

		patchListing(mine, "{\"prodMufcDate\":\"20200101\"}").andExpect(status().isOk());

		assertThat(prodIdOf(userId, mine)).isEqualTo(before);
	}

	@Test
	@DisplayName("상품 칸이 422 로 막히면 같은 요청의 매물 칸(상품상태)도 안 바뀐다")
	void productRejectionRollsBackListingFields() throws Exception {
		createProduct(otherUserCookie(), "노트북 U", "삼성", "OLD");
		String mine = createProduct(authCookie, "노트북 U", "삼성", null);

		patchListing(mine, "{\"prodNo\":\"N-3\",\"prodState\":\"단순 개봉\"}")
			.andExpect(status().isUnprocessableEntity());

		assertThat(jdbc.queryForObject("select prod_state from trd_prod_reg where user_id = ? and reg_date = ?", String.class, userId, mine)).isEqualTo("미개봉");
	}

	@Test
	@DisplayName("상품 칸 검증: 상품명 공백·51자, 카테고리 공백은 400 VALIDATION")
	void productFieldValidation() throws Exception {
		String mine = createProduct(authCookie, "노트북 U", "삼성", null);

		patchListing(mine, "{\"prodName\":\"   \"}").andExpect(status().isBadRequest()).andExpect(jsonPath("$.fields.prodName").isString());
		patchListing(mine, "{\"prodName\":\"%s\"}".formatted("가".repeat(51))).andExpect(status().isBadRequest()).andExpect(jsonPath("$.fields.prodName").isString());
		patchListing(mine, "{\"prodBrand\":\"\"}").andExpect(status().isBadRequest()).andExpect(jsonPath("$.fields.prodBrand").isString());
		patchListing(mine, "{\"categoryCode\":\" \"}").andExpect(status().isBadRequest()).andExpect(jsonPath("$.fields.categoryCode").isString());
	}

	@Test
	@DisplayName("남의 매물의 상품 칸은 고칠 수 없다 — 403")
	void cannotEditOthersProductFields() throws Exception {
		String mine = createProduct(authCookie, "노트북 U", "삼성", null);

		mvc.perform(patch("/api/v1/listings/" + uid(userId) + "/" + mine).cookie(otherUserCookie())
				.contentType(MediaType.APPLICATION_JSON).content("{\"prodName\":\"해킹\"}"))
			.andExpect(status().isForbidden());
	}


	@Test
	@DisplayName("이름을 바꿔 새 상품을 만들 때 옛 상품의 데이터시트·사진 키를 물려주지 않는다 — 처음 등록한 다른 판매자의 파일일 수 있다")
	void renameDoesNotCopyOldProductFiles() throws Exception {
		String mine = createProduct(authCookie, "노트북 U", "삼성", null);
		String oldProduct = prodIdOf(userId, mine);
		jdbc.update("update trd_prod_master set prod_data_sheet = 'private/listings/datasheets/2026/10/other.pdf', prod_image = 'public/listings/photos/2026/10/other.jpg' where prod_id = ?", oldProduct);

		patchListing(mine, "{\"prodName\":\"완전 새 상품\"}").andExpect(status().isOk());

		String created = prodIdOf(userId, mine);
		assertThat(created).isNotEqualTo(oldProduct);
		assertThat(jdbc.queryForObject("select prod_data_sheet from trd_prod_master where prod_id = ?", String.class, created)).isNull();
		// 등록에 사진이 필수라 새 상품은 옛 상품(처음 등록한 다른 판매자)의 사진이 아니라 이 매물의 첫 사진을 쓴다
		String ownFirstPhoto = jdbc.queryForObject("select prod_photo_1 from trd_prod_reg where user_id = ? and reg_date = ?", String.class,
				userId, mine);
		assertThat(ownFirstPhoto).isNotNull();
		assertThat(jdbc.queryForObject("select prod_image from trd_prod_master where prod_id = ?", String.class, created))
			.isEqualTo(ownFirstPhoto);
	}

	@Test
	@DisplayName("이름을 바꿔 새 상품을 만드는 요청이 업로드 키 오류(400)로 실패하면 상품도 만들어지지 않고 매물은 옛 상품 그대로")
	void renameThenInvalidUploadKeyRollsBackNewProduct() throws Exception {
		String mine = createProduct(authCookie, "노트북 U", "삼성", null);
		String before = prodIdOf(userId, mine);
		int productsBefore = jdbc.queryForObject("select count(*) from trd_prod_master", Integer.class);

		patchListing(mine, "{\"prodName\":\"완전 새 상품\",\"testReport\":\"private/listings/test-reports/2026/10/not-uploaded.pdf\"}")
			.andExpect(status().isBadRequest());

		assertThat(prodIdOf(userId, mine)).isEqualTo(before);
		assertThat(jdbc.queryForObject("select count(*) from trd_prod_master", Integer.class)).isEqualTo(productsBefore);
	}

	// ---- 상품마스터에서 고르기 (스펙 2026-10-14-listing-from-master) ----

	private Product master(String prodId, String name, String photo, String dataSheet) {
		return productRepository.saveAndFlush(Product.builder().prodId(prodId).majorCategory("P01").middleCategory("Q01").minorCategory("R001").prodName(name)
			.prodNo("MASTER-1").prodBrand("마스터사").prodSpecInfo("마스터 사양").prodPhoto1(photo).prodDataSheet(dataSheet)
			.regDate("20261014120000").build());
	}

	@Test
	@DisplayName("마스터를 고르면 상품 칸은 마스터 값이고 요청의 상품 칸은 무시한다. 사진·데이터시트를 안 올리면 마스터 것을 복사한다")
	void selectingMasterUsesMasterAndCopiesFiles() throws Exception {
		master("KP-2026-900001", "마스터 상품", "public/listings/photos/2026/10/m.jpg", "private/listings/datasheets/2026/10/m.pdf");

		mvc.perform(post("/api/v1/listings").cookie(authCookie)
				.contentType(MediaType.APPLICATION_JSON).content("""
					{"prodId":"KP-2026-900001","categoryCode":"NOPE","prodName":"무시될 이름","prodBrand":"무시",
					 "tradeType":"등록","deliveryDate":"20991231","prodState":"미개봉","salesUnitPrice":1000,"salesQuantity":1}
					"""))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.data.prodId").value("KP-2026-900001"))
			.andExpect(jsonPath("$.data.prodName").value("마스터 상품"))
			.andExpect(jsonPath("$.data.prodBrand").value("마스터사"))
			.andExpect(jsonPath("$.data.prodNo").value("MASTER-1"))
			.andExpect(jsonPath("$.data.photos.length()").value(1))
			.andExpect(jsonPath("$.data.photos[0]").value("public/listings/photos/2026/10/m.jpg"))
			.andExpect(jsonPath("$.data.listingDataSheet").value("private/listings/datasheets/2026/10/m.pdf"));

		assertThat(jdbc.queryForObject("select count(*) from trd_prod_master", Integer.class)).isEqualTo(1);
	}

	@Test
	@DisplayName("마스터를 골라도 사진·데이터시트를 올리면 올린 것이 우선이고 마스터 값은 바뀌지 않는다")
	void ownFilesWinOverMasterFiles() throws Exception {
		master("KP-2026-900001", "마스터 상품", "public/listings/photos/2026/10/m.jpg", "private/listings/datasheets/2026/10/m.pdf");
		String photo = uploaded(authCookie, UploadKind.LISTING_PHOTO);
		String sheet = uploaded(authCookie, UploadKind.LISTING_DATASHEET);

		mvc.perform(post("/api/v1/listings").cookie(authCookie)
				.contentType(MediaType.APPLICATION_JSON).content("""
					{"prodId":"KP-2026-900001","tradeType":"등록","deliveryDate":"20991231","prodState":"미개봉","salesUnitPrice":1000,"salesQuantity":1,
					 "photos":["%s"],"listingDataSheet":"%s"}
					""".formatted(photo, sheet)))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.data.photos[0]").value(photo))
			.andExpect(jsonPath("$.data.listingDataSheet").value(sheet));

		assertThat(jdbc.queryForObject("select prod_image from trd_prod_master where prod_id = 'KP-2026-900001'", String.class))
			.isEqualTo("public/listings/photos/2026/10/m.jpg");
	}

	@Test
	@DisplayName("마스터에도 사진이 없고 올리지도 않으면 400 fields.photos")
	void masterWithoutPhotoStillNeedsMainPhoto() throws Exception {
		master("KP-2026-900001", "사진 없는 마스터", null, null);

		mvc.perform(post("/api/v1/listings").cookie(authCookie)
				.contentType(MediaType.APPLICATION_JSON).content("""
					{"prodId":"KP-2026-900001","tradeType":"등록","deliveryDate":"20991231","prodState":"미개봉","salesUnitPrice":1000,"salesQuantity":1}
					"""))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.fields.photos").value("대표 사진을 올려 주세요."));
	}

	@Test
	@DisplayName("없는 prodId 면 400 fields.prodId")
	void unknownProdIdIsBadRequest() throws Exception {
		mvc.perform(post("/api/v1/listings").cookie(authCookie).with(mainPhoto(authCookie))
				.contentType(MediaType.APPLICATION_JSON).content("""
					{"prodId":"KP-2026-999999","tradeType":"등록","deliveryDate":"20991231","prodState":"미개봉","salesUnitPrice":1000,"salesQuantity":1}
					"""))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.fields.prodId").value("없는 상품입니다."));
	}

	@Test
	@DisplayName("마스터를 안 고르면 카테고리·상품명·제조사가 필수 — 빠진 칸마다 400 fields")
	void directInputRequiresProductFields() throws Exception {
		mvc.perform(post("/api/v1/listings").cookie(authCookie).with(mainPhoto(authCookie))
				.contentType(MediaType.APPLICATION_JSON).content("""
					{"tradeType":"등록","deliveryDate":"20991231","prodState":"미개봉","salesUnitPrice":1000,"salesQuantity":1}
					"""))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.fields.categoryCode").value("필수 입력입니다."))
			.andExpect(jsonPath("$.fields.prodName").value("필수 입력입니다."))
			.andExpect(jsonPath("$.fields.prodBrand").value("필수 입력입니다."));
	}

	@Test
	@DisplayName("직접 입력으로 새 마스터가 만들어지면 올린 데이터시트가 마스터 데이터시트가 된다")
	void directInputSavesDataSheetToNewMaster() throws Exception {
		String sheet = uploaded(authCookie, UploadKind.LISTING_DATASHEET);

		mvc.perform(post("/api/v1/listings").cookie(authCookie).with(mainPhoto(authCookie))
				.contentType(MediaType.APPLICATION_JSON).content("""
					{"categoryCode":"P01-Q01-R001","prodName":"새 마스터","prodBrand":"새제조사",
					 "tradeType":"등록","deliveryDate":"20991231","prodState":"미개봉","salesUnitPrice":1000,"salesQuantity":1,"listingDataSheet":"%s"}
					""".formatted(sheet)))
			.andExpect(status().isCreated());

		assertThat(jdbc.queryForObject("select prod_data_sheet from trd_prod_master where prod_name = '새 마스터'", String.class))
			.isEqualTo(sheet);
	}


	/** 요청·주소의 판매자 키는 공개용 uid (2026-12-02) — DB 칸·소유자 비교는 로그인 아이디 그대로 */
	private String uid(String loginId) {
		return jdbc.queryForObject("select uid from trd_user_info where user_id = ?", String.class, loginId);
	}
}
