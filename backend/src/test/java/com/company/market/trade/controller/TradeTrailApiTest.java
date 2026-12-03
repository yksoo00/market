package com.company.market.trade.controller;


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

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 거래 진행 내역과 취소됨 목록 (계획 2026-12-03-trade-trail-view.md) */
@Import(TestInfraConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class TradeTrailApiTest {

	static final String REG_A = "20261020100000";

	static final String REG_B = "20261020100001";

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

	String sellerId;

	String buyerId;

	Cookie seller;

	Cookie buyer;

	@BeforeEach
	void setUp() {
		cleanUp();
		sellerId = newUser("adjseller", "01055550001");
		buyerId = newUser("adjbuyer", "01055550002");
		seller = cookieOf(sellerId);
		buyer = cookieOf(buyerId);
		listing(REG_A, "QUOTEAPI01", "서버 R740", 1000, 10);
		listing(REG_B, "QUOTEAPI02", "스위치 C9300", 500, 100);
	}

	@AfterEach
	void cleanUp() {
		jdbc.update("delete from trd_trade_history");
		jdbc.update("delete from trd_trade_info");
		jdbc.update("delete from trd_prod_reg");
		jdbc.update("delete from trd_prod_master");
		jdbc.update("delete from trd_user_info");
	}

	private String newUser(String loginId, String phone) {
		return users.saveAndFlush(User.builder().kind(UserKind.PERSONAL).loginId(loginId).passwordHash("$2a$12$hash")
			.nickname(loginId).nicknameUsage("Y").email(loginId + "@example.com").name("홍길동").phone(phone)
			.phoneHash(hasher.hash(phone)).build()).getLoginId();
	}

	private Cookie cookieOf(String id) {
		return new Cookie(AuthCookies.ACCESS, jwtProvider.createAccessToken(id));
	}

	private void listing(String regDate, String prodId, String name, int price, int stock) {
		productRepository.saveAndFlush(Product.builder().prodId(prodId).majorCategory("P01").middleCategory("Q01").minorCategory("R001")
			.prodName(name).prodBrand("Dell").regDate(regDate).build());
		listingRepository.saveAndFlush(Listing.builder().userId(sellerId).regDate(regDate).prodId(prodId)
			.tradeType("등록").prodState("미개봉").salesUnitPrice(price).salesQuantity(stock).stockQuantity(stock)
			.minOrderQuantity(1).orderUnit(1).deliveryDate("20991231").build());
	}

	private static String item(String seller, String regDate, int price, int quantity) {
		return item(seller, regDate, price, quantity, "20991130");
	}

	/** reqDeliDate = null 이면 칸을 빼고 보낸다 */
	private static String item(String seller, String regDate, int price, int quantity, String reqDeliDate) {
		return """
				{"sellerId":"%s","regDate":"%s","orderUnitPrice":%d,"orderQuantity":%d,"remarks":"단가 조정 부탁"%s}
				""".formatted(seller, regDate, price, quantity,
				reqDeliDate == null ? "" : ",\"reqDeliDate\":\"" + reqDeliDate + "\"");
	}

	private ResultActions quotes(Cookie who, String... items) throws Exception {
		return mvc.perform(post("/api/v1/trades/quotes").cookie(who).contentType(MediaType.APPLICATION_JSON)
			.content("{\"items\":[" + String.join(",", items) + "]}"));
	}

	private String quoted(int quantity) throws Exception {
		quotes(buyer, item(uid(sellerId), REG_A, 800, quantity, "20991130")).andExpect(status().isCreated());
		return jdbc.queryForObject("select trade_id from trd_trade_info where trade_stats = '견적요청'", String.class);
	}

	private ResultActions adjust(Cookie who, String tradeId, int price, String date, int count) throws Exception {
		return mvc.perform(post("/api/v1/trades/" + tradeId + "/adjust").cookie(who).contentType(MediaType.APPLICATION_JSON)
			.content("{\"orderUnitPrice\":%d,\"reqDeliDate\":\"%s\",\"adjustCount\":%d}".formatted(price, date, count)));
	}

	/** 지금 값을 보고 있되 횟수만 count 로 주장하는 답 */
	private ResultActions reply(Cookie who, String tradeId, String what, int count) throws Exception {
		String body = TurnBodies.current(jdbc, tradeId).replaceFirst("\"adjustCount\":[0-9]+", "\"adjustCount\":" + count);
		return replyWith(who, tradeId, what, body);
	}

	private ResultActions replyWith(Cookie who, String tradeId, String what, String body) throws Exception {
		return mvc.perform(post("/api/v1/trades/" + tradeId + "/" + what).cookie(who).contentType(MediaType.APPLICATION_JSON).content(body));
	}

	private ResultActions cancel(Cookie who, String tradeId) throws Exception {
		return mvc.perform(post("/api/v1/trades/" + tradeId + "/cancel").cookie(who));
	}

	private String uid(String loginId) {
		return jdbc.queryForObject("select uid from trd_user_info where user_id = ?", String.class, loginId);
	}

	private ResultActions trailOf(Cookie who, String tradeId) throws Exception {
		return mvc.perform(get("/api/v1/trades/" + tradeId + "/trail").cookie(who));
	}

	private ResultActions canceled(Cookie who, int page) throws Exception {
		return mvc.perform(get("/api/v1/trades/canceled?page=" + page).cookie(who));
	}

	@Test
	@DisplayName("진행 내역: 오래된 순으로 한 일·한 사람·단가·수량·납품희망일. 구매자와 판매자가 같은 목록을 본다")
	void trailShowsWhoDidWhat() throws Exception {
		String id = quoted(1);
		adjust(seller, id, 900, "20991130", 0).andExpect(status().isOk());
		adjust(buyer, id, 850, "20991201", 1).andExpect(status().isOk());
		reply(seller, id, "accept", 2).andExpect(status().isOk());

		for (Cookie who : new Cookie[] { buyer, seller }) {
			trailOf(who, id).andExpect(status().isOk())
				.andExpect(jsonPath("$.data[*].action").value(contains("quoteRequest", "adjust", "adjust", "accept")))
				.andExpect(jsonPath("$.data[*].actor").value(contains("buyer", "seller", "buyer", "seller")))
				.andExpect(jsonPath("$.data[*].unitPrice").value(contains(800, 900, 850, 850)))
				.andExpect(jsonPath("$.data[2].quantity").value(1))
				.andExpect(jsonPath("$.data[2].reqDeliDate").value("20991201"))
				.andExpect(jsonPath("$.data[0].at").value(matchesPattern("\\d{14}")))
				// 로그인 아이디는 어디에도 담지 않는다
				.andExpect(content().string(not(containsString(sellerId))))
				.andExpect(content().string(not(containsString(buyerId))));
		}
	}

	@Test
	@DisplayName("거절 뒤 재요청은 한 목록에 이어지고, 취소한 뒤에도 볼 수 있다 — 취소한 사람은 비운다")
	void trailSurvivesRejectRequoteAndCancel() throws Exception {
		String id = quoted(1);
		adjust(seller, id, 900, "20991130", 0).andExpect(status().isOk());
		reply(buyer, id, "reject", 1).andExpect(status().isOk());
		quotes(buyer, item(uid(sellerId), REG_A, 700, 1, "20991130")).andExpect(status().isCreated());
		cancel(buyer, id).andExpect(status().isNoContent());

		trailOf(seller, id).andExpect(status().isOk())
			.andExpect(jsonPath("$.data[*].action").value(contains("quoteRequest", "adjust", "reject", "quoteRequest", "cancel")))
			.andExpect(jsonPath("$.data[2].actor").value("buyer"))
			.andExpect(jsonPath("$.data[4].actor").value(nullValue()));
	}

	@Test
	@DisplayName("이력이 쌓이기 전의 내 거래는 빈 목록, 남에게는 404")
	void tradeWithoutHistoryIsEmpty() throws Exception {
		String id = quoted(1);
		jdbc.update("delete from trd_trade_history where trade_id = ?", id);
		trailOf(buyer, id).andExpect(status().isOk()).andExpect(jsonPath("$.data", hasSize(0)));
		trailOf(seller, id).andExpect(status().isOk()).andExpect(jsonPath("$.data", hasSize(0)));
		trailOf(cookieOf(newUser("adjother", "01055550003")), id).andExpect(status().isNotFound());
	}

	@Test
	@DisplayName("남의 거래와 없는 거래는 같은 404, 비로그인은 401")
	void trailIsOnlyForParties() throws Exception {
		String id = quoted(1);
		Cookie other = cookieOf(newUser("adjother", "01055550003"));
		trailOf(other, id).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("TRADE_NOT_FOUND"));
		trailOf(buyer, "99999999999").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("TRADE_NOT_FOUND"));
		mvc.perform(get("/api/v1/trades/" + id + "/trail")).andExpect(status().isUnauthorized());
	}

	@Test
	@DisplayName("취소됨 목록: 구매자·판매자에게 각자의 쪽으로 보이고, 남에게는 안 보이고, 취소가 아닌 거래는 없다")
	void canceledListShowsOnlyMine() throws Exception {
		String gone = quoted(1);
		cancel(buyer, gone).andExpect(status().isNoContent());
		quotes(buyer, item(uid(sellerId), REG_B, 400, 2, "20991130")).andExpect(status().isCreated());

		canceled(buyer, 1).andExpect(status().isOk())
			.andExpect(jsonPath("$.data.items", hasSize(1)))
			.andExpect(jsonPath("$.data.items[0].tradeId").value(gone))
			.andExpect(jsonPath("$.data.items[0].side").value("buy"))
			.andExpect(jsonPath("$.data.items[0].prodName").value("서버 R740"))
			.andExpect(jsonPath("$.data.items[0].counterpartNickname").value("adjseller"))
			.andExpect(jsonPath("$.data.items[0].unitPrice").value(800))
			.andExpect(jsonPath("$.data.items[0].quantity").value(1))
			.andExpect(jsonPath("$.data.total").value(1))
			.andExpect(jsonPath("$.data.totalPages").value(1));
		canceled(seller, 1).andExpect(jsonPath("$.data.items[0].side").value("sell"))
			.andExpect(jsonPath("$.data.items[0].counterpartNickname").value("adjbuyer"));
		canceled(cookieOf(newUser("adjother", "01055550003")), 1).andExpect(jsonPath("$.data.items", hasSize(0)))
			.andExpect(jsonPath("$.data.totalPages").value(1));
		mvc.perform(get("/api/v1/trades/canceled")).andExpect(status().isUnauthorized());
	}

	@Test
	@DisplayName("취소됨 목록은 최신순 20건씩, page 가 1 보다 작으면 400")
	void canceledListIsPaged() throws Exception {
		for (int i = 0; i < 21; i++) {
			jdbc.update("""
					insert into trd_trade_history (user_id, trade_id, trade_date, prod_id, trade_type, seller_id, trade_unit_price,
						trade_quantity, trade_amount, trade_stats, adjust_count)
					select ?, ?, ?, 'QUOTEAPI01', trade_type, ?, 800, 1, 800, '취소', 0 from (values ('견적조정')) v(trade_type)
					""", buyerId, "261203%05d".formatted(i), "202612030000%02d".formatted(i), sellerId);
		}
		canceled(buyer, 1).andExpect(jsonPath("$.data.items", hasSize(20)))
			.andExpect(jsonPath("$.data.items[0].tradeId").value("26120300020"))
			.andExpect(jsonPath("$.data.total").value(21)).andExpect(jsonPath("$.data.totalPages").value(2));
		canceled(buyer, 2).andExpect(jsonPath("$.data.items", hasSize(1))).andExpect(jsonPath("$.data.page").value(2));
		canceled(buyer, 0).andExpect(status().isBadRequest()).andExpect(jsonPath("$.fields.page").exists());
		canceled(buyer, Integer.MAX_VALUE).andExpect(status().isBadRequest()).andExpect(jsonPath("$.fields.page").exists());
	}

}
