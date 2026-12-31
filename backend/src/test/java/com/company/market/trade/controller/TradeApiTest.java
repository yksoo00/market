package com.company.market.trade.controller;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.CompletableFuture;

import com.company.market.TestInfraConfiguration;
import com.company.market.common.auth.AuthCookies;
import com.company.market.common.auth.JwtProvider;
import com.company.market.common.crypto.PiiHasher;
import com.company.market.common.exception.ApiException;
import com.company.market.common.exception.ErrorCode;
import com.company.market.listing.domain.Listing;
import com.company.market.listing.domain.Product;
import com.company.market.listing.repository.ListingRepository;
import com.company.market.listing.dto.ListingUpdateRequest;
import com.company.market.listing.repository.ProductRepository;
import com.company.market.listing.service.ListingService;
import com.company.market.trade.dto.TradeCreateRequest;
import com.company.market.trade.service.TradeService;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 구매요청·거래완료·취소·목록 API. 데이터는 repository·jdbc 로 직접 만든다 */
@Import(TestInfraConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class TradeApiTest {

	static final String REG_DATE = "20261015100000";

	@Autowired
	MockMvc mvc;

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

	@Autowired
	TradeService tradeService;

	@Autowired
	ListingService listingService;

	@Autowired
	TransactionTemplate tx;

	String sellerId;

	String buyerId;

	Cookie seller;

	Cookie buyer;

	@BeforeEach
	void setUp() {
		cleanUp();
		sellerId = newUser("tradeseller", "01012340001");
		buyerId = newUser("tradebuyer", "01012340002");
		seller = new Cookie(AuthCookies.ACCESS, jwtProvider.createAccessToken(sellerId));
		buyer = new Cookie(AuthCookies.ACCESS, jwtProvider.createAccessToken(buyerId));
	}

	@AfterEach
	void cleanUp() {
		jdbc.update("delete from trd_trade_history");
		jdbc.update("delete from trd_trade_info");
		jdbc.update("delete from trd_prod_reg");
		jdbc.update("delete from trd_prod_master");
		jdbc.update("delete from trd_user_info");
	}

	/** 별명 사용(Y) 사용자 — 별명이 로그인 아이디와 같아 테스트에서 알아보기 쉽다 */
	private String newUser(String loginId, String phone) {
		return users.saveAndFlush(User.builder().kind(UserKind.PERSONAL).loginId(loginId).passwordHash("$2a$12$hash")
			.nickname(loginId).nicknameUsage("Y").email(loginId + "@example.com").name("홍길동").phone(phone)
			.phoneHash(hasher.hash(phone)).build()).getLoginId();
	}

	@Test
	@DisplayName("별명을 쓰지 않는 상대는 로그인 아이디로 보인다 (사용자 결정 2026-12-28)")
	void counterpartWithoutNicknameShowsLoginId() throws Exception {
		jdbc.update("update trd_user_info set nickname_usage = 'N' where user_id = ?", sellerId);
		listing(1000, 10, 1, 1, null);
		request(buyer, body(1, future())).andExpect(status().isCreated())
			.andExpect(jsonPath("$.data.counterpartNickname").value(sellerId));
	}

	/** 판매자 매물: 단가·재고·최소주문량·주문단위·납기일(null 이면 없음) */
	private void listing(int price, int stock, int minOrder, int unit, String deliveryDate) {
		productRepository.saveAndFlush(Product.builder().prodId("TRADEAPI01").majorCategory("P01").middleCategory("Q01").minorCategory("R001")
			.prodName("서버 R740").prodBrand("Dell").regDate(REG_DATE).build());
		listingRepository.saveAndFlush(Listing.builder().userId(sellerId).regDate(REG_DATE).prodId("TRADEAPI01")
			.tradeType("등록").prodState("단순 개봉").salesUnitPrice(price).salesQuantity(stock).stockQuantity(stock)
			.minOrderQuantity(minOrder).orderUnit(unit).deliveryDate(deliveryDate == null ? "2099-12-31" : deliveryDate).build());
	}

	private ResultActions request(Cookie who, String body) throws Exception {
		return mvc.perform(post("/api/v1/trades").cookie(who).contentType(MediaType.APPLICATION_JSON).content(body));
	}

	private String body(int quantity, String reqDeliDate) {
		return body(quantity, reqDeliDate, 1000);
	}

	/** seenUnitPrice = 구매 화면에서 본 단가 (null 이면 보내지 않는다) */
	private String body(int quantity, String reqDeliDate, Integer seenUnitPrice) {
		return """
				{"sellerId":"%s","regDate":"%s","orderQuantity":%d%s%s,"remarks":"빠른 납품 부탁"}
				""".formatted(uid(sellerId), REG_DATE, quantity, ",\"reqDeliDate\":\"" + (reqDeliDate == null ? "2099-12-31" : reqDeliDate) + "\"",
				seenUnitPrice == null ? "" : ",\"seenUnitPrice\":" + seenUnitPrice);
	}

	/** 지금 그 매물의 단가 — 서비스를 직접 부르는 테스트가 "화면에서 본 단가"로 쓴다 */
	private int priceOf(String regDate) {
		return jdbc.queryForObject("select sales_unit_price from trd_prod_reg where reg_date = ?", Integer.class, regDate);
	}

	private Integer stock() {
		return jdbc.queryForObject("select stock_quantity from trd_prod_reg where user_id = ?", Integer.class, sellerId);
	}

	private static String future() {
		return LocalDate.now(ZoneId.of("Asia/Seoul")).plusDays(7).toString();
	}

	// ---- 구매요청 ----

	@Test
	@DisplayName("구매요청: 재고가 줄고 거래정보가 매물 값 복사로 생긴다")
	void requestReservesStockAndCopiesListing() throws Exception {
		listing(1000, 10, 2, 2, "2099-12-31");

		request(buyer, body(4, future()))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.data.tradeStats").value("requested"))
			.andExpect(jsonPath("$.data.tradeType").value("purchase"))
			.andExpect(jsonPath("$.data.salesUnitPrice").value(1000))
			.andExpect(jsonPath("$.data.amount").value(4000))
			.andExpect(jsonPath("$.data.orderUnitPrice").value(1000))
			.andExpect(jsonPath("$.data.prodName").value("서버 R740"))
			.andExpect(jsonPath("$.data.counterpartNickname").value("tradeseller"))
			.andExpect(jsonPath("$.data.tradeId").value(org.hamcrest.Matchers.matchesPattern("\\d{11}")));

		assertThat(stock()).isEqualTo(6);
		var row = jdbc.queryForMap("select * from trd_trade_info where user_id = ?", buyerId);
		assertThat(row.get("seller_id")).isEqualTo(sellerId);
		assertThat(row.get("prod_id")).isEqualTo("TRADEAPI01");
		assertThat(row.get("prod_state")).isEqualTo("단순 개봉");
		assertThat(row.get("sales_unit_price")).isEqualTo(1000);
		assertThat(row.get("stock_quantity")).isEqualTo(10);
		assertThat(row.get("prov_date")).isEqualTo("2099-12-31");
		assertThat(row.get("order_unit_price")).isEqualTo(1000);
		assertThat(row.get("trade_type")).isEqualTo("거래");
		assertThat(row.get("trade_stats")).isEqualTo("구매요청");
		assertThat(row.get("remarks")).isEqualTo("빠른 납품 부탁");
	}

	@Test
	@DisplayName("로그인 없이 구매요청하면 401")
	void requestRequiresAuth() throws Exception {
		listing(1000, 10, 1, 1, null);
		mvc.perform(post("/api/v1/trades").contentType(MediaType.APPLICATION_JSON).content(body(1, future())))
			.andExpect(status().isUnauthorized());
	}

	@Test
	@DisplayName("내 매물은 구매할 수 없다 — 403 TRADE_OWN_LISTING")
	void cannotBuyOwnListing() throws Exception {
		listing(1000, 10, 1, 1, null);
		request(seller, body(1, future())).andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("TRADE_OWN_LISTING"));
		assertThat(stock()).isEqualTo(10);
	}

	@Test
	@DisplayName("거래완료된 매물은 409 LISTING_COMPLETED")
	void completedListingRejected() throws Exception {
		listing(1000, 10, 1, 1, null);
		jdbc.update("update trd_prod_reg set dt_expire = '20261015120000'");
		request(buyer, body(1, future())).andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("LISTING_COMPLETED"));
	}

	@Test
	@DisplayName("없는 매물은 404")
	void missingListing() throws Exception {
		request(buyer, body(1, future())).andExpect(status().isNotFound());
	}

	@Test
	@DisplayName("최소주문량 미만·주문단위 배수 아님·금액 int 초과는 400 fields.orderQuantity")
	void quantityRules() throws Exception {
		listing(1000, 100, 4, 2, null);
		request(buyer, body(2, future())).andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.fields.orderQuantity").value("최소주문량(4) 이상 주문해 주세요."));
		request(buyer, body(5, future())).andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.fields.orderQuantity").value("주문단위(2)의 배수로 주문해 주세요."));
		assertThat(stock()).isEqualTo(100);
	}

	@Test
	@DisplayName("단가 × 수량이 int 범위를 넘으면 400 fields.orderQuantity")
	void amountOverflow() throws Exception {
		listing(1_000_000_000, 100, 1, 1, null);
		request(buyer, body(3, future(), 1_000_000_000)).andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.fields.orderQuantity").value("한 번에 주문할 수 있는 금액을 넘었습니다."));
	}

	@Test
	@DisplayName("화면에서 본 단가가 지금 매물 단가와 다르면 409 — 거래 행도 재고도 안 바뀐다")
	void staleUnitPriceRejected() throws Exception {
		listing(1000, 10, 1, 1, null);
		jdbc.update("update trd_prod_reg set sales_unit_price = 1500 where reg_date = ?", REG_DATE);
		request(buyer, body(2, future(), 1000)).andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("TRADE_PRICE_CHANGED"));
		assertThat(jdbc.queryForObject("select count(*) from trd_trade_info", Integer.class)).isZero();
		assertThat(stock()).isEqualTo(10);
	}

	@Test
	@DisplayName("단가가 내려가도 본 단가와 다르면 같게 409")
	void loweredUnitPriceRejectedToo() throws Exception {
		listing(1000, 10, 1, 1, null);
		jdbc.update("update trd_prod_reg set sales_unit_price = 800 where reg_date = ?", REG_DATE);
		request(buyer, body(2, future(), 1000)).andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("TRADE_PRICE_CHANGED"));
		assertThat(jdbc.queryForObject("select count(*) from trd_trade_info", Integer.class)).isZero();
	}

	@Test
	@DisplayName("본 단가 없이 구매하면 400 fields.seenUnitPrice")
	void seenUnitPriceRequired() throws Exception {
		listing(1000, 10, 1, 1, null);
		request(buyer, body(1, future(), null)).andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.fields.seenUnitPrice").exists());
	}

	@Test
	@DisplayName("과거 납품희망일은 400, 형식이 틀리면 400")
	void pastOrMalformedReqDeliDate() throws Exception {
		listing(1000, 10, 1, 1, null);
		request(buyer, body(1, "2020-01-01")).andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.fields.reqDeliDate").value("납품희망일은 오늘 이후 날짜로 입력하세요."));
		request(buyer, body(1, "2026/10/20")).andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.fields.reqDeliDate").exists());
	}

	@Test
	@DisplayName("납품희망일 없이 구매하면 400 fields.reqDeliDate — 정의서 NOT NULL, 화면 기본값은 제공가능일 (2026-10-27)")
	void reqDeliDateRequired() throws Exception {
		listing(1000, 10, 1, 1, "2099-12-31");
		request(buyer, body(1, "")).andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.fields.reqDeliDate").value("납품희망일을 입력해 주세요."));
		request(buyer, """
				{"sellerId":"%s","regDate":"%s","orderQuantity":1}
				""".formatted(uid(sellerId), REG_DATE)).andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.fields.reqDeliDate").value("납품희망일을 입력해 주세요."));
	}

	@Test
	@DisplayName("재고보다 많이 주문하면 409 TRADE_OUT_OF_STOCK, 재고는 그대로")
	void outOfStock() throws Exception {
		listing(1000, 3, 1, 1, null);
		request(buyer, body(4, future())).andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("TRADE_OUT_OF_STOCK"));
		assertThat(stock()).isEqualTo(3);
		assertThat(jdbc.queryForObject("select count(*) from trd_trade_info", Integer.class)).isZero();
	}

	@Test
	@DisplayName("동시 요청: 재고 5에 3개씩 2건이면 하나만 성공하고 재고는 2")
	void concurrentRequestsCannotOversell() throws Exception {
		listing(1000, 5, 1, 1, null);
		String secondBuyer = newUser("tradebuyer2", "01012340003");
		CountDownLatch start = new CountDownLatch(1);
		ExecutorService pool = Executors.newFixedThreadPool(2);
		List<Future<Boolean>> results = new ArrayList<>();
		for (String who : List.of(buyerId, secondBuyer)) {
			results.add(pool.submit(() -> {
				start.await();
				try {
					tradeService.request(who, new TradeCreateRequest(uid(sellerId), REG_DATE, 3, future(), null, priceOf(REG_DATE)));
					return true;
				}
				catch (ApiException e) {
					assertThat(e.getCode()).isEqualTo(ErrorCode.TRADE_OUT_OF_STOCK);
					return false;
				}
			}));
		}
		start.countDown();
		int succeeded = 0;
		for (Future<Boolean> r : results) {
			succeeded += r.get() ? 1 : 0;
		}
		pool.shutdown();

		assertThat(succeeded).isEqualTo(1);
		assertThat(stock()).isEqualTo(2);
		assertThat(jdbc.queryForObject("select count(*) from trd_trade_info", Integer.class)).isEqualTo(1);
	}

	@Test
	@DisplayName("매물 삭제와 첫 구매요청이 동시에 와도 500 은 없다 — 삭제가 이기면 구매 404, 구매가 이기면 삭제 409")
	void deleteAndFirstRequestRace() throws Exception {
		ExecutorService pool = Executors.newFixedThreadPool(2);
		try {
			for (int i = 0; i < 20; i++) {
				jdbc.update("delete from trd_trade_info");
				jdbc.update("delete from trd_prod_reg");
				jdbc.update("delete from trd_prod_master");
				listing(1000, 10, 1, 1, null);
				CountDownLatch start = new CountDownLatch(1);
				Future<String> delete = pool.submit(() -> outcome(start,
						() -> listingService.delete(uid(sellerId), REG_DATE, sellerId)));
				Future<String> request = pool.submit(() -> outcome(start,
						() -> tradeService.request(buyerId, new TradeCreateRequest(uid(sellerId), REG_DATE, 1, future(), null, priceOf(REG_DATE)))));
				start.countDown();
				String deleted = delete.get();
				String requested = request.get();

				int listings = jdbc.queryForObject("select count(*) from trd_prod_reg", Integer.class);
				int tradeRows = jdbc.queryForObject("select count(*) from trd_trade_info", Integer.class);
				if ("ok".equals(deleted)) {
					assertThat(requested).isEqualTo(ErrorCode.LISTING_NOT_FOUND.name());
					assertThat(listings).isZero();
					assertThat(tradeRows).isZero();
				}
				else {
					assertThat(deleted).isEqualTo(ErrorCode.LISTING_HAS_TRADES.name());
					assertThat(requested).isEqualTo("ok");
					assertThat(listings).isEqualTo(1);
					assertThat(tradeRows).isEqualTo(1);
				}
			}
		}
		finally {
			pool.shutdown();
		}
	}

	/** "ok" | ApiException 코드 | 그 밖의 예외(= 500) 클래스 이름 */
	private static String outcome(CountDownLatch start, Runnable action) throws InterruptedException {
		start.await();
		try {
			action.run();
			return "ok";
		}
		catch (ApiException e) {
			return e.getCode().name();
		}
		catch (RuntimeException e) {
			return e.getClass().getName() + ": " + e.getMessage();
		}
	}

	@Test
	@DisplayName("같은 Idempotency-Key 로 다시 보내면 같은 거래를 돌려주고 재고는 한 번만 준다")
	void idempotentRequest() throws Exception {
		listing(1000, 10, 1, 1, null);
		String key = UUID.randomUUID().toString();
		String first = mvc.perform(post("/api/v1/trades").cookie(buyer).header("Idempotency-Key", key)
				.contentType(MediaType.APPLICATION_JSON).content(body(2, future())))
			.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
		String tradeId = first.replaceAll(".*\"tradeId\":\"([^\"]+)\".*", "$1");

		mvc.perform(post("/api/v1/trades").cookie(buyer).header("Idempotency-Key", key)
				.contentType(MediaType.APPLICATION_JSON).content(body(2, future())))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.data.tradeId").value(tradeId));
		assertThat(stock()).isEqualTo(8);
	}

	@Test
	@DisplayName("판매자가 단가를 고치는 중에 온 구매요청이 옛 단가를 보고 보낸 것이면 거절되고, 새 단가를 보고 다시 보내면 고친 뒤의 단가로 저장된다")
	void requestWaitsForConcurrentListingEdit() throws Exception {
		listing(1000, 10, 1, 1, null);
		CountDownLatch edited = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		// 판매자 수정: 단가 2000 으로 바꾸고 커밋 전에 멈춘다 (행 잠금을 쥔 채)
		CompletableFuture<Void> edit = CompletableFuture.runAsync(() -> tx.executeWithoutResult(s -> {
			listingService.update(uid(sellerId), REG_DATE, sellerId, new ListingUpdateRequest(null, null, 2000, null, null, null,
					null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null));
			edited.countDown();
			try {
				release.await(10, TimeUnit.SECONDS);
			}
			catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		}));
		assertThat(edited.await(10, TimeUnit.SECONDS)).isTrue();
		CompletableFuture<String> purchase = CompletableFuture.supplyAsync(() -> requested(1));
		Thread.sleep(300);
		release.countDown();
		edit.get(10, TimeUnit.SECONDS);
		// 요청은 수정이 커밋되기 전의 단가(1000)를 보고 보냈다 — 잠금이 풀린 뒤 2000 과 달라 거절되고, 옛 단가로 저장되지 않는다
		org.assertj.core.api.Assertions.assertThatThrownBy(() -> purchase.get(10, TimeUnit.SECONDS))
			.hasRootCauseInstanceOf(com.company.market.common.exception.ApiException.class);
		assertThat(jdbc.queryForObject("select count(*) from trd_trade_info", Integer.class)).isZero();
		assertThat(stock()).isEqualTo(10);

		String tradeId = tradeService.request(buyerId, new TradeCreateRequest(uid(sellerId), REG_DATE, 1, future(), null, 2000)).tradeId();
		assertThat(jdbc.queryForObject("select order_unit_price from trd_trade_info where trade_id = ?", Integer.class, tradeId))
			.isEqualTo(2000);
	}

	// ---- 판매자에게 보이는 묶인 수량 (2026-12-02) ----

	private void insertHeldRow(String userId, String tradeId, String tradeType, String stats, int quantity, String seller) {
		jdbc.update("""
				insert into trd_trade_info (user_id, trade_id, trade_type, seller_id, prod_reg_date, prod_id, order_unit_price,
					order_quantity, prov_date, req_deli_date, trade_stats)
				values (?, ?, ?, ?, ?, 'TRADEAPI01', 1000, ?, '2099-12-31', '2099-12-31', ?)
				""", userId, tradeId, tradeType, seller, REG_DATE, quantity, stats);
	}

	@Test
	@DisplayName("held-quantities: 내 매물별로 장바구니·수락된 견적·구매요청이 묶은 수량의 합계 — 견적요청·구매확정·남의 매물은 뺀다")
	void heldQuantitiesCountOnlyHoldingRows() throws Exception {
		listing(1000, 100, 1, 1, null);
		String other = newUser("tradeheld2", "01012340099");
		insertHeldRow(buyerId, "26120210101", "거래", "구매요청", 2, sellerId);
		insertHeldRow(buyerId, "26120210102", "구매검토", "장바구니", 4, sellerId);
		insertHeldRow(other, "26120210103", "견적조정", "견적수락", 3, sellerId);
		// 묶지 않는 상태: 견적요청(다른 구매자 — 구매자·매물당 견적은 하나), 구매확정
		insertHeldRow(buyerId, "26120210104", "견적조정", "견적요청", 50, sellerId);
		insertHeldRow(other, "26120210105", "거래", "구매확정", 60, sellerId);
		// 남의 매물(판매자가 구매자인 행)은 내 판매자 합계에 안 들어간다
		insertHeldRow(sellerId, "26120210106", "거래", "구매요청", 70, buyerId);

		mvc.perform(get("/api/v1/trades/held-quantities").cookie(seller)).andExpect(status().isOk())
			.andExpect(jsonPath("$.data['" + REG_DATE + "']").value(9));
		// 구매자는 자기가 판매자인 매물(위 70개 행)만 본다 — 판매자의 9 와 섞이지 않는다
		mvc.perform(get("/api/v1/trades/held-quantities").cookie(buyer)).andExpect(status().isOk())
			.andExpect(jsonPath("$.data['" + REG_DATE + "']").value(70));
		// 묶인 게 없는 사람은 빈 객체
		Cookie nobody = new Cookie(AuthCookies.ACCESS, jwtProvider.createAccessToken(other));
		mvc.perform(get("/api/v1/trades/held-quantities").cookie(nobody)).andExpect(status().isOk())
			.andExpect(jsonPath("$.data['" + REG_DATE + "']").doesNotExist());
	}

	@Test
	@DisplayName("held-quantities: 로그인 없이는 401")
	void heldQuantitiesRequireLogin() throws Exception {
		mvc.perform(get("/api/v1/trades/held-quantities")).andExpect(status().isUnauthorized());
	}

	// ---- 대기 견적의 재고 부족 표시 (2026-12-03) ----

	private void expectStockShort(Cookie who, String role, boolean expected) throws Exception {
		mvc.perform(get("/api/v1/trades?role=" + role + "&active=true").cookie(who)).andExpect(status().isOk())
			.andExpect(jsonPath("$.data.items[0].stockShort").value(expected));
	}

	@Test
	@DisplayName("대기 견적 수량이 남은 재고보다 많으면 stockShort — 재고가 돌아오면 사라지고, 수락된 견적엔 안 붙는다")
	void pendingQuoteShowsStockShort() throws Exception {
		listing(1000, 3, 1, 1, null);
		jdbc.update("""
				insert into trd_trade_info (user_id, trade_id, trade_type, seller_id, prod_reg_date, prod_id, sales_unit_price,
					order_unit_price, order_quantity, prov_date, req_deli_date, trade_stats)
				values (?, '26120310101', '견적조정', ?, ?, 'TRADEAPI01', 1000, 900, 10, '2099-12-31', '2099-12-31', '견적요청')
				""", buyerId, sellerId, REG_DATE);
		expectStockShort(buyer, "buyer", true);
		expectStockShort(seller, "seller", true);

		jdbc.update("update trd_prod_reg set stock_quantity = 10 where reg_date = ?", REG_DATE);
		expectStockShort(buyer, "buyer", false);

		jdbc.update("update trd_prod_reg set stock_quantity = 0 where reg_date = ?", REG_DATE);
		jdbc.update("update trd_trade_info set trade_stats = '견적수락'");
		expectStockShort(buyer, "buyer", false);
	}

	// ---- 직접 구매 전 내 견적 확인 (2026-12-03) ----

	private void insertQuoteRow(String buyer, String tradeId, String stats) {
		jdbc.update("""
				insert into trd_trade_info (user_id, trade_id, trade_type, seller_id, prod_reg_date, prod_id, order_unit_price,
					order_quantity, prov_date, req_deli_date, trade_stats)
				values (?, ?, '견적조정', ?, ?, 'TRADEAPI01', 900, 3, '2099-12-31', '2099-12-31', ?)
				""", buyer, tradeId, sellerId, REG_DATE, stats);
	}

	private ResultActions myQuote(Cookie who) throws Exception {
		return mvc.perform(get("/api/v1/trades/my-quote").param("sellerId", uid(sellerId)).param("regDate", REG_DATE).cookie(who));
	}

	@Test
	@DisplayName("my-quote: 이 매물에 대한 내 대기·수락 견적을 돌려준다")
	void myQuoteReturnsPendingOrAcceptedQuote() throws Exception {
		listing(1000, 10, 1, 1, null);
		insertQuoteRow(buyerId, "26120310001", "견적요청");
		myQuote(buyer).andExpect(status().isOk())
			.andExpect(jsonPath("$.data.tradeId").value("26120310001"))
			.andExpect(jsonPath("$.data.tradeStats").value("quoteRequested"))
			.andExpect(jsonPath("$.data.orderUnitPrice").value(900))
			.andExpect(jsonPath("$.data.orderQuantity").value(3));
		jdbc.update("update trd_trade_info set trade_stats = '견적수락'");
		myQuote(buyer).andExpect(jsonPath("$.data.tradeStats").value("quoteAccepted"));
	}

	@Test
	@DisplayName("my-quote: 거절된 견적·견적 없음·남의 견적은 비어 있다")
	void myQuoteEmptyForRejectedNoneOrOthers() throws Exception {
		listing(1000, 10, 1, 1, null);
		myQuote(buyer).andExpect(status().isOk()).andExpect(jsonPath("$.data.tradeId").doesNotExist());
		insertQuoteRow(buyerId, "26120310002", "견적거절");
		myQuote(buyer).andExpect(jsonPath("$.data.tradeId").doesNotExist());
		jdbc.update("update trd_trade_info set trade_stats = '견적요청'");
		String other = newUser("tradequoteother", "01012340077");
		myQuote(new Cookie(AuthCookies.ACCESS, jwtProvider.createAccessToken(other))).andExpect(status().isOk())
			.andExpect(jsonPath("$.data.tradeId").doesNotExist());
	}

	@Test
	@DisplayName("my-quote: 로그인 없이는 401, 없는 매물은 404")
	void myQuoteRequiresLoginAndListing() throws Exception {
		listing(1000, 10, 1, 1, null);
		mvc.perform(get("/api/v1/trades/my-quote").param("sellerId", uid(sellerId)).param("regDate", REG_DATE))
			.andExpect(status().isUnauthorized());
		mvc.perform(get("/api/v1/trades/my-quote").param("sellerId", uid(sellerId)).param("regDate", "20000101000000").cookie(buyer))
			.andExpect(status().isNotFound());
	}

	// ---- 거래완료·취소 ----

	private String requested(int quantity) {
		return tradeService.request(buyerId, new TradeCreateRequest(uid(sellerId), REG_DATE, quantity, future(), null, priceOf(REG_DATE))).tradeId();
	}

	private ResultActions action(Cookie who, String tradeId, String what) throws Exception {
		var request = post("/api/v1/trades/" + tradeId + "/" + what).cookie(who);
		if (what.equals("accept") || what.equals("reject")) {
			request.contentType(MediaType.APPLICATION_JSON).content(turnBody(tradeId));
		}
		return mvc.perform(request);
	}

	private String turnBody(String tradeId) {
		return TurnBodies.current(jdbc, tradeId);
	}

	private int historyCount() {
		return jdbc.queryForObject("select count(*) from trd_trade_history", Integer.class);
	}

	private String statsOf(String tradeId) {
		return jdbc.queryForObject("select trade_stats from trd_trade_info where trade_id = ?", String.class, tradeId);
	}

	/** 그 거래가 이력에 지나온 단계 (쌓인 순서) — 2026-12-02 부터 상태가 바뀔 때마다 쌓는다 */
	private List<String> trail(String tradeId) {
		return jdbc.queryForList("select trade_stats from trd_trade_history where trade_id = ? order by trade_date", String.class, tradeId);
	}

	@Test
	@DisplayName("구매자가 거래완료하면 구매확정, 거래이력 1줄(구매확정·단가·수량·금액)")
	void buyerCompletes() throws Exception {
		listing(1000, 10, 1, 1, null);
		String tradeId = requested(3);

		action(buyer, tradeId, "complete").andExpect(status().isOk())
			.andExpect(jsonPath("$.data.tradeStats").value("confirmed"));

		assertThat(statsOf(tradeId)).isEqualTo("구매확정");
		assertThat(jdbc.queryForObject("select trade_type from trd_trade_info where trade_id = ?", String.class, tradeId))
			.isEqualTo("거래");
		assertThat(trail(tradeId)).containsExactly("구매요청", "구매확정");
		var row = jdbc.queryForMap("select * from trd_trade_history where trade_id = ? and trade_stats = '구매확정'", tradeId);
		assertThat(row.get("trade_type")).isEqualTo("거래");
		assertThat(row.get("prod_id")).isEqualTo("TRADEAPI01");
		assertThat(row.get("seller_id")).isEqualTo(sellerId);
		assertThat(row.get("user_id")).isEqualTo(buyerId);
		assertThat(row.get("trade_unit_price")).isEqualTo(1000);
		assertThat(row.get("trade_quantity")).isEqualTo(3);
		assertThat(row.get("trade_amount")).isEqualTo(3000);
		assertThat((String) row.get("trade_date")).hasSize(14);
		assertThat(stock()).isEqualTo(7);
	}

	@Test
	@DisplayName("직접 구매 → 취소: 구매요청·취소가 쌓이고, 거래정보 거래일시는 마지막으로 바뀐 때(구매요청) 그대로. 거래ID 는 다시 쓰이지 않는다")
	void purchaseTrailAndTradeDate() throws Exception {
		listing(1000, 10, 1, 1, null);
		String first = requested(2);
		assertThat(jdbc.queryForObject("select trade_date from trd_trade_info where trade_id = ?", String.class, first))
			.isEqualTo(jdbc.queryForObject("select trade_date from trd_trade_history where trade_id = ?", String.class, first))
			.hasSize(14);
		var line = jdbc.queryForMap("select * from trd_trade_history where trade_id = ?", first);
		assertThat(line).containsEntry("trade_stats", "구매요청").containsEntry("trade_type", "거래").containsEntry("adjust_count", 0)
			.containsEntry("trade_quantity", 2).containsEntry("req_deli_date", future().replace("-", ""));

		action(buyer, first, "cancel").andExpect(status().isNoContent());
		String second = requested(1);

		assertThat(second).isNotEqualTo(first);
	}

	@Test
	@DisplayName("거래 응답의 판매자 키는 공개용 uid 이고 로그인 아이디가 아니다 (2026-12-02)")
	void responseCarriesPublicSellerId() throws Exception {
		listing(1000, 10, 1, 1, null);
		String sellerUid = jdbc.queryForObject("select uid from trd_user_info where user_id = ?", String.class, sellerId);
		requested(1);

		mvc.perform(get("/api/v1/trades?role=buyer&active=true").cookie(buyer)).andExpect(status().isOk())
			.andExpect(jsonPath("$.data.items[0].sellerId").value(sellerUid));
	}

	@Test
	@DisplayName("구매요청의 판매자 키가 로그인 아이디면 매물이 없는 것과 같은 404 — 로그인 아이디로 존재를 확인할 수 없다 (2026-12-02)")
	void sellerLoginIdIsNotAccepted() throws Exception {
		listing(1000, 10, 1, 1, null);
		request(buyer, body(1, null).replace(uid(sellerId), sellerId)).andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("LISTING_NOT_FOUND"));
		request(buyer, body(1, null).replace(uid(sellerId), "UP000000000")).andExpect(status().isNotFound());
		assertThat(stock()).isEqualTo(10);
	}

	@Test
	@DisplayName("판매자는 거래완료를 못 한다 — 403, 상태 그대로")
	void sellerCannotComplete() throws Exception {
		listing(1000, 10, 1, 1, null);
		String tradeId = requested(1);

		action(seller, tradeId, "complete").andExpect(status().isForbidden());
		assertThat(statsOf(tradeId)).isEqualTo("구매요청");
		assertThat(trail(tradeId)).containsExactly("구매요청");
	}

	@Test
	@DisplayName("무료나눔(주문 단가 0원) 거래는 판매자만 거래완료 — 구매자·제3자 403, 거래이력 금액 0 (이슈 44)")
	void freeShareCompletedBySellerOnly() throws Exception {
		listing(0, 10, 1, 1, null);
		String tradeId = requested(2);
		Cookie stranger = new Cookie(AuthCookies.ACCESS, jwtProvider.createAccessToken(newUser("tradestranger", "01012340009")));

		action(buyer, tradeId, "complete").andExpect(status().isForbidden());
		action(stranger, tradeId, "complete").andExpect(status().isForbidden());
		assertThat(statsOf(tradeId)).isEqualTo("구매요청");

		action(seller, tradeId, "complete").andExpect(status().isOk())
			.andExpect(jsonPath("$.data.tradeStats").value("confirmed"));
		var row = jdbc.queryForMap("select * from trd_trade_history where trade_id = ? and trade_stats = '구매확정'", tradeId);
		assertThat(row.get("trade_unit_price")).isEqualTo(0);
		assertThat(row.get("trade_amount")).isEqualTo(0);
	}

	@Test
	@DisplayName("완료 권한은 요청 때 저장한 주문 단가를 따른다 — 요청 뒤 매물 단가를 바꿔도 그대로")
	void completeFollowsOrderPriceNotListingPrice() throws Exception {
		listing(1000, 10, 1, 1, null);
		String paid = requested(1);
		jdbc.update("update trd_prod_reg set sales_unit_price = 0 where user_id = ?", sellerId);
		String free = requested(1);
		jdbc.update("update trd_prod_reg set sales_unit_price = 1000 where user_id = ?", sellerId);

		action(seller, paid, "complete").andExpect(status().isForbidden());
		action(buyer, paid, "complete").andExpect(status().isOk());
		action(buyer, free, "complete").andExpect(status().isForbidden());
		action(seller, free, "complete").andExpect(status().isOk());
	}

	@Test
	@DisplayName("구매자도 판매자도 아니면 취소 403")
	void strangerCannotCancel() throws Exception {
		listing(1000, 10, 1, 1, null);
		String tradeId = requested(1);
		Cookie stranger = new Cookie(AuthCookies.ACCESS, jwtProvider.createAccessToken(newUser("tradestranger", "01012340009")));

		action(stranger, tradeId, "cancel").andExpect(status().isForbidden());
		assertThat(statsOf(tradeId)).isEqualTo("구매요청");
	}

	@Test
	@DisplayName("없는 거래는 404 TRADE_NOT_FOUND")
	void missingTrade() throws Exception {
		action(buyer, "26101510999", "complete").andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("TRADE_NOT_FOUND"));
	}

	@Test
	@DisplayName("판매자가 취소하면 거래 행이 지워지고 재고 복원, 재고 0이던 매물도 판매완료가 아니라 계속 거래 중이고 수정된다")
	void sellerCancelsRestoresStock() throws Exception {
		listing(1000, 4, 1, 1, null);
		String tradeId = requested(4);
		// 재고가 0 이 돼도 구매 확정 전에는 판매완료가 아니다 (2026-11-02)
		assertThat(stock()).isZero();
		assertThat(jdbc.queryForObject("select dt_expire from trd_prod_reg where user_id = ?", String.class, sellerId)).isNull();

		action(seller, tradeId, "cancel").andExpect(status().isNoContent());

		assertThat(jdbc.queryForObject("select count(*) from trd_trade_info where trade_id = ?", Integer.class, tradeId)).isZero();
		assertThat(stock()).isEqualTo(4);
		assertThat(jdbc.queryForObject("select dt_expire from trd_prod_reg where user_id = ?", String.class, sellerId)).isNull();
		assertThat(trail(tradeId)).containsExactly("구매요청", "취소");
		mvc.perform(patch("/api/v1/listings/" + uid(sellerId) + "/" + REG_DATE).cookie(seller)
				.contentType(MediaType.APPLICATION_JSON).content("{\"salesUnitPrice\":1200}"))
			.andExpect(status().isOk());
	}

	private String expireOf() {
		return jdbc.queryForObject("select dt_expire from trd_prod_reg where user_id = ?", String.class, sellerId);
	}

	@Test
	@DisplayName("판매완료는 재고가 0 이 된 때가 아니라 구매 확정 때 — 재고 0 이어도 확정 전엔 거래 중, 확정하면 판매완료 (2026-11-02)")
	void soldOutOnlyAtConfirmation() throws Exception {
		listing(1000, 3, 1, 1, null);
		String tradeId = requested(3);
		assertThat(stock()).isZero();
		assertThat(expireOf()).isNull();

		action(buyer, tradeId, "complete").andExpect(status().isOk());
		assertThat(expireOf()).isNotNull();
	}

	@Test
	@DisplayName("마지막 두 건이 동시에 확정돼도 판매완료가 빠지지 않는다 — 재고 0 인데 거래 중으로 남지 않는다")
	void concurrentLastConfirmationsStillMarkSoldOut() throws Exception {
		for (int round = 0; round < 5; round++) {
			jdbc.update("delete from trd_trade_history");
			jdbc.update("delete from trd_trade_info");
			jdbc.update("delete from trd_prod_reg");
			jdbc.update("delete from trd_prod_master");
			listing(1000, 2, 1, 1, null);
			String otherId = newUser("tradeconc" + round, "0101234" + (7100 + round));
			Cookie other = new Cookie(AuthCookies.ACCESS, jwtProvider.createAccessToken(otherId));
			String first = requested(1);
			String second = tradeService.request(otherId, new TradeCreateRequest(uid(sellerId), REG_DATE, 1, future(), null, priceOf(REG_DATE))).tradeId();
			CountDownLatch start = new CountDownLatch(1);
			ExecutorService pool = Executors.newFixedThreadPool(2);
			var a = pool.submit(() -> {
				start.await();
				return action(buyer, first, "complete").andReturn().getResponse().getStatus();
			});
			var b = pool.submit(() -> {
				start.await();
				return action(other, second, "complete").andReturn().getResponse().getStatus();
			});
			start.countDown();
			assertThat(a.get()).isEqualTo(200);
			assertThat(b.get()).isEqualTo(200);
			pool.shutdown();
			assertThat(stock()).isZero();
			assertThat(expireOf()).isNotNull();
		}
	}

	@Test
	@DisplayName("묶인 건이 더 남아 있으면 확정해도 판매완료가 아니다 — 마지막 건이 확정될 때 판매완료, 먼저 취소된 건의 수량이 돌아오면 계속 거래 중")
	void notSoldOutWhileOtherHoldsRemain() throws Exception {
		listing(1000, 2, 1, 1, null);
		String otherId = newUser("tradeother", "01012340007");
		Cookie other = new Cookie(AuthCookies.ACCESS, jwtProvider.createAccessToken(otherId));
		String first = requested(1);
		String second = tradeService.request(otherId, new TradeCreateRequest(uid(sellerId), REG_DATE, 1, future(), null, priceOf(REG_DATE))).tradeId();
		assertThat(stock()).isZero();

		action(buyer, first, "complete").andExpect(status().isOk());
		assertThat(expireOf()).isNull();

		// 남은 건을 취소하면 수량이 돌아오므로 판매완료가 아니다
		action(other, second, "cancel").andExpect(status().isNoContent());
		assertThat(stock()).isEqualTo(1);
		assertThat(expireOf()).isNull();

		String third = tradeService.request(otherId, new TradeCreateRequest(uid(sellerId), REG_DATE, 1, future(), null, priceOf(REG_DATE))).tradeId();
		action(other, third, "complete").andExpect(status().isOk());
		assertThat(stock()).isZero();
		assertThat(expireOf()).isNotNull();
	}

	@Test
	@DisplayName("구매자도 취소할 수 있다")
	void buyerCancels() throws Exception {
		listing(1000, 10, 1, 1, null);
		String tradeId = requested(2);

		action(buyer, tradeId, "cancel").andExpect(status().isNoContent());
		assertThat(stock()).isEqualTo(10);
	}

	@Test
	@DisplayName("확정 뒤 취소·두 번 확정은 409 TRADE_NOT_PENDING, 취소한(지워진) 거래는 404, 이력은 구매요청·구매확정 / 구매요청·취소")
	void onlyPendingTradesChange() throws Exception {
		listing(1000, 10, 1, 1, null);
		String confirmed = requested(1);
		action(buyer, confirmed, "complete").andExpect(status().isOk());
		action(buyer, confirmed, "complete").andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("TRADE_NOT_PENDING"));
		action(seller, confirmed, "cancel").andExpect(status().isConflict());

		String canceled = requested(1);
		action(buyer, canceled, "cancel").andExpect(status().isNoContent());
		action(buyer, canceled, "complete").andExpect(status().isNotFound());
		action(buyer, canceled, "cancel").andExpect(status().isNotFound());

		assertThat(trail(confirmed)).containsExactly("구매요청", "구매확정");
		assertThat(trail(canceled)).containsExactly("구매요청", "취소");
		assertThat(stock()).isEqualTo(9);
	}

	@Test
	@DisplayName("구매자 확정과 판매자 취소가 동시에 오면 하나만 성공하고 재고·이력은 이긴 쪽과 맞다")
	void concurrentCompleteAndCancel() throws Exception {
		listing(1000, 10, 1, 1, null);
		String tradeId = requested(3);
		CountDownLatch start = new CountDownLatch(1);
		ExecutorService pool = Executors.newFixedThreadPool(2);
		Future<Boolean> complete = pool.submit(() -> {
			start.await();
			return attempt(() -> tradeService.complete(buyerId, tradeId));
		});
		Future<Boolean> cancel = pool.submit(() -> {
			start.await();
			return attempt(() -> tradeService.cancel(sellerId, tradeId, com.company.market.trade.dto.TradeCancelRequest.UNSEEN));
		});
		start.countDown();
		boolean completed = complete.get();
		boolean canceled = cancel.get();
		pool.shutdown();

		assertThat(completed ^ canceled).isTrue();
		assertThat(trail(tradeId)).containsExactly("구매요청", completed ? "구매확정" : "취소");
		assertThat(stock()).isEqualTo(completed ? 7 : 10);
	}

	private static boolean attempt(Runnable action) {
		try {
			action.run();
			return true;
		}
		catch (ApiException e) {
			// 취소가 이기면 행이 지워져 나중에 읽는 쪽은 404
			assertThat(e.getCode()).isIn(ErrorCode.TRADE_NOT_PENDING, ErrorCode.TRADE_NOT_FOUND);
			return false;
		}
	}

	// ---- 목록·요청 건수 ----

	static final String REG_DATE_2 = "20261015100001";

	private void secondListing() {
		productRepository.saveAndFlush(Product.builder().prodId("TRADEAPI02").majorCategory("P01").middleCategory("Q01").minorCategory("R001")
			.prodName("스위치 C9300").prodBrand("Cisco").regDate(REG_DATE_2).build());
		listingRepository.saveAndFlush(Listing.builder().userId(sellerId).regDate(REG_DATE_2).prodId("TRADEAPI02")
			.tradeType("등록").prodState("미개봉").salesUnitPrice(500).salesQuantity(100).stockQuantity(100)
			.minOrderQuantity(1).orderUnit(1).deliveryDate("2026-12-31").build());
	}

	private String requestAs(String who, String regDate, int quantity, String remarks) {
		return tradeService.request(who, new TradeCreateRequest(uid(sellerId), regDate, quantity, future(), remarks, priceOf(regDate))).tradeId();
	}

	@Test
	@DisplayName("구매자 목록: 내 거래만 최신순, 상대 닉네임은 판매자, 이메일·전화 없음")
	void buyerList() throws Exception {
		listing(1000, 100, 1, 1, null);
		String other = newUser("tradebuyer2", "01012340003");
		String first = requestAs(buyerId, REG_DATE, 1, null);
		requestAs(other, REG_DATE, 1, null);
		String second = requestAs(buyerId, REG_DATE, 2, null);

		mvc.perform(get("/api/v1/trades?role=buyer").cookie(buyer))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data.items", hasSize(2)))
			.andExpect(jsonPath("$.data.items[0].tradeId").value(second))
			.andExpect(jsonPath("$.data.items[1].tradeId").value(first))
			.andExpect(jsonPath("$.data.items[0].counterpartNickname").value("tradeseller"))
			.andExpect(jsonPath("$.data.items[0].prodName").value("서버 R740"))
			.andExpect(jsonPath("$.data.items[0].email").doesNotExist())
			.andExpect(jsonPath("$.data.items[0].phone").doesNotExist())
			.andExpect(jsonPath("$.data.nextCursor").value(nullValue()));
	}

	@Test
	@DisplayName("판매자 목록: 받은 요청만, reg 로 한 매물만, 상대 닉네임은 구매자")
	void sellerListFilteredByListing() throws Exception {
		listing(1000, 100, 1, 1, null);
		secondListing();
		requestAs(buyerId, REG_DATE, 1, "첫 매물");
		String onSecond = requestAs(buyerId, REG_DATE_2, 1, "둘째 매물");

		mvc.perform(get("/api/v1/trades?role=seller").cookie(seller))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data.items", hasSize(2)));
		mvc.perform(get("/api/v1/trades?role=seller&reg=" + REG_DATE_2).cookie(seller))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data.items", hasSize(1)))
			.andExpect(jsonPath("$.data.items[0].tradeId").value(onSecond))
			.andExpect(jsonPath("$.data.items[0].remarks").value("둘째 매물"))
			.andExpect(jsonPath("$.data.items[0].counterpartNickname").value("tradebuyer"));
		// 구매자에게 판매자 목록은 비어 있다 (남의 매물 요청이 안 보임)
		mvc.perform(get("/api/v1/trades?role=seller").cookie(buyer))
			.andExpect(jsonPath("$.data.items", hasSize(0)));
	}

	@Test
	@DisplayName("20개가 넘으면 nextCursor 로 다음 페이지")
	void cursorPaging() throws Exception {
		listing(1, 1000, 1, 1, null);
		for (int i = 0; i < 21; i++) {
			requestAs(buyerId, REG_DATE, 1, null);
		}
		String page = mvc.perform(get("/api/v1/trades?role=buyer").cookie(buyer))
			.andExpect(jsonPath("$.data.items", hasSize(20)))
			.andReturn().getResponse().getContentAsString();
		String cursor = page.replaceAll(".*\"nextCursor\":\"([^\"]+)\".*", "$1");

		mvc.perform(get("/api/v1/trades?role=buyer&cursor=" + cursor).cookie(buyer))
			.andExpect(jsonPath("$.data.items", hasSize(1)))
			.andExpect(jsonPath("$.data.nextCursor").value(nullValue()));
	}

	@Test
	@DisplayName("거래 목록 커서 형식이 틀리면 400 fields.cursor, 비우면 첫 페이지")
	void malformedCursor() throws Exception {
		mvc.perform(get("/api/v1/trades?role=buyer&cursor=abc").cookie(buyer)).andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("VALIDATION"))
			.andExpect(jsonPath("$.fields.cursor").exists());
		mvc.perform(get("/api/v1/trades?role=buyer&cursor=").cookie(buyer)).andExpect(status().isOk());
	}

	@Test
	@DisplayName("구매요청이 있는 매물은 상품을 바꿀 수 없다 — 409, 거래는 산 상품 그대로 (2026-12-02, 전엔 거래가 새 상품을 따라갔다)")
	void purchaseBlocksListingProductChange() throws Exception {
		listing(1000, 10, 1, 1, null);
		String tradeId = requested(1);
		mvc.perform(patch("/api/v1/listings/" + uid(sellerId) + "/" + REG_DATE).cookie(seller)
				.contentType(MediaType.APPLICATION_JSON).content("{\"prodName\":\"새 이름 서버\"}"))
			.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("LISTING_PRODUCT_LOCKED"));

		mvc.perform(get("/api/v1/trades?role=buyer").cookie(buyer))
			.andExpect(jsonPath("$.data.items[0].prodName").value("서버 R740"));
		action(buyer, tradeId, "complete").andExpect(jsonPath("$.data.prodName").value("서버 R740"));
	}

	@Test
	@DisplayName("구매요청이 없고 대기 견적만 있으면 상품을 바꿀 수 있고 그 거래도 새 상품을 가리킨다 — 거래는 매물 PK 세 값으로 찾는다 (2026-10-27)")
	void pendingQuoteFollowsListingProductChange() throws Exception {
		listing(1000, 10, 1, 1, null);
		jdbc.update("""
				insert into trd_trade_info (user_id, trade_id, trade_type, seller_id, prod_reg_date, prod_id, order_unit_price,
					order_quantity, prov_date, req_deli_date, trade_stats)
				values (?, '26120210201', '견적조정', ?, ?, 'TRADEAPI01', 900, 1, '2099-12-31', '2099-12-31', '견적요청')
				""", buyerId, sellerId, REG_DATE);
		mvc.perform(patch("/api/v1/listings/" + uid(sellerId) + "/" + REG_DATE).cookie(seller)
				.contentType(MediaType.APPLICATION_JSON).content("{\"prodName\":\"새 이름 서버\"}"))
			.andExpect(status().isOk());

		assertThat(jdbc.queryForObject("select prod_id from trd_trade_info where trade_id = '26120210201'", String.class))
			.isEqualTo(jdbc.queryForObject("select prod_id from trd_prod_reg where user_id = ? and reg_date = ?", String.class, sellerId, REG_DATE))
			.isNotEqualTo("TRADEAPI01");
	}

	@Test
	@DisplayName("role 이 없거나 다른 값이면 400 fields.role, 비로그인은 401")
	void listValidation() throws Exception {
		mvc.perform(get("/api/v1/trades").cookie(buyer)).andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.fields.role").exists());
		mvc.perform(get("/api/v1/trades?role=admin").cookie(buyer)).andExpect(status().isBadRequest());
		mvc.perform(get("/api/v1/trades?role=buyer")).andExpect(status().isUnauthorized());
	}

	@Test
	@DisplayName("pending-counts: 내 매물별 구매요청 상태 건수만")
	void pendingCounts() throws Exception {
		listing(1000, 100, 1, 1, null);
		secondListing();
		requestAs(buyerId, REG_DATE, 1, null);
		requestAs(buyerId, REG_DATE, 1, null);
		tradeService.cancel(buyerId, requestAs(buyerId, REG_DATE, 1, null), com.company.market.trade.dto.TradeCancelRequest.UNSEEN);
		tradeService.complete(buyerId, requestAs(buyerId, REG_DATE, 1, null));
		requestAs(buyerId, REG_DATE_2, 1, null);

		mvc.perform(get("/api/v1/trades/pending-counts").cookie(seller))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data['" + REG_DATE + "']").value(2))
			.andExpect(jsonPath("$.data['" + REG_DATE_2 + "']").value(1));
		mvc.perform(get("/api/v1/trades/pending-counts").cookie(buyer))
			.andExpect(jsonPath("$.data").isEmpty());
	}


	/** 요청·주소의 판매자 키는 공개용 uid (2026-12-02) — DB 칸·소유자 비교는 로그인 아이디 그대로 */
	private String uid(String loginId) {
		return jdbc.queryForObject("select uid from trd_user_info where user_id = ?", String.class, loginId);
	}
}
