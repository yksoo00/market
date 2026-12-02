package com.company.market.trade.controller;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import com.company.market.TestInfraConfiguration;
import com.company.market.common.auth.AuthCookies;
import com.company.market.common.auth.JwtProvider;
import com.company.market.common.crypto.PiiHasher;
import com.company.market.listing.domain.Listing;
import com.company.market.listing.domain.Product;
import com.company.market.listing.repository.ListingRepository;
import com.company.market.listing.repository.ProductRepository;
import com.company.market.trade.repository.TradeInfoRepository;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 견적 조정과 차례별 수락·거절·취소 (스펙 2026-12-01-quote-adjust-design.md) */
@Import(TestInfraConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class QuoteAdjustApiTest {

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

	@Autowired
	TradeInfoRepository tradeRepository;

	@Autowired
	PlatformTransactionManager txManager;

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

	private int tradeCount() {
		return jdbc.queryForObject("select count(*) from trd_trade_info", Integer.class);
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

	private ResultActions cancelSeen(Cookie who, String tradeId, String stats, int count) throws Exception {
		return mvc.perform(post("/api/v1/trades/" + tradeId + "/cancel").cookie(who).contentType(MediaType.APPLICATION_JSON)
			.content("{\"tradeStats\":\"" + stats + "\",\"adjustCount\":" + count + "}"));
	}

	private ResultActions cancel(Cookie who, String tradeId) throws Exception {
		return mvc.perform(post("/api/v1/trades/" + tradeId + "/cancel").cookie(who));
	}

	private void setCount(String tradeId, Integer count) {
		jdbc.update("update trd_trade_info set adjust_count = ? where trade_id = ?", count, tradeId);
	}

	private Object column(String tradeId, String name) {
		return jdbc.queryForMap("select * from trd_trade_info where trade_id = ?", tradeId).get(name);
	}

	private int stockOf(String regDate) {
		return jdbc.queryForObject("select stock_quantity from trd_prod_reg where reg_date = ?", Integer.class, regDate);
	}

	/** 그 거래가 이력에 지나온 줄 (쌓인 순서) — [거래상태, 조정회수, 단가, 납품희망일] (2026-12-02 거래 이력) */
	private List<List<Object>> trail(String tradeId) {
		return jdbc.queryForList("select trade_stats, adjust_count, trade_unit_price, req_deli_date from trd_trade_history "
				+ "where trade_id = ? order by trade_date", tradeId).stream()
			.map(r -> List.of(r.get("trade_stats"), r.get("adjust_count"), r.get("trade_unit_price"), r.get("req_deli_date")))
			.toList();
	}

	@Test
	@DisplayName("조정마다 이력에 견적요청 한 줄 — 그때의 조정회수·단가·납품희망일, 마지막은 구매자 수락. 거래정보 거래일시는 마지막 줄과 같다")
	void adjustmentsLeaveTrail() throws Exception {
		String id = quoted(1);
		adjust(seller, id, 900, "20991130", 0).andExpect(status().isOk());
		adjust(buyer, id, 850, "20991201", 1).andExpect(status().isOk());
		adjust(seller, id, 870, "20991201", 2).andExpect(status().isOk());
		reply(buyer, id, "accept", 3).andExpect(status().isOk());

		assertThat(trail(id)).containsExactly(
				List.of("견적요청", 0, 800, "20991130"),
				List.of("견적요청", 1, 900, "20991130"),
				List.of("견적요청", 2, 850, "20991201"),
				List.of("견적요청", 3, 870, "20991201"),
				List.of("견적수락", 3, 870, "20991201"));
		assertThat(column(id, "trade_date")).isEqualTo(
				jdbc.queryForObject("select max(trade_date) from trd_trade_history where trade_id = ?", String.class, id));
	}

	@Test
	@DisplayName("협상 중 거절·취소도 그때의 조정회수로 남는다")
	void rejectAndCancelDuringNegotiationLeaveTrail() throws Exception {
		String rejected = quoted(1);
		adjust(seller, rejected, 900, "20991130", 0).andExpect(status().isOk());
		reply(buyer, rejected, "reject", 1).andExpect(status().isOk());
		assertThat(trail(rejected)).containsExactly(
				List.of("견적요청", 0, 800, "20991130"), List.of("견적요청", 1, 900, "20991130"), List.of("견적거절", 1, 900, "20991130"));

		// 거절 뒤 재요청은 새 협상 — 조정회수 0 으로 돌아간다
		quotes(buyer, item(uid(sellerId), REG_A, 700, 1, "20991130")).andExpect(status().isCreated());
		adjust(seller, rejected, 800, "20991130", 0).andExpect(status().isOk());
		cancel(seller, rejected).andExpect(status().isNoContent());
		assertThat(trail(rejected)).containsExactly(
				List.of("견적요청", 0, 800, "20991130"), List.of("견적요청", 1, 900, "20991130"), List.of("견적거절", 1, 900, "20991130"),
				List.of("견적요청", 0, 700, "20991130"), List.of("견적요청", 1, 800, "20991130"), List.of("취소", 1, 800, "20991130"));
	}

	@Test
	@DisplayName("단가는 내 직전 제안과 상대 직전 제안 사이, 양 끝 제외 — 801~999 만 통과, 사이에 정수가 없으면 단가는 못 바꾼다 (2026-12-02)")
	void priceMustBeBetweenPreviousOffers() throws Exception {
		String id = quoted(1);
		// 판매자 첫 조정: 내 직전 제안 = 등록단가 1000, 상대 직전 제안 = 구매자 요청 800
		for (int price : new int[] { 799, 800, 1000, 1001 }) {
			adjust(seller, id, price, "20991130", 0).andExpect(status().isBadRequest()).andExpect(jsonPath("$.fields.orderUnitPrice").exists());
		}
		adjust(seller, id, 801, "20991130", 0).andExpect(status().isOk()).andExpect(jsonPath("$.data.orderUnitPrice").value(801));

		// 구매자: 내 직전 제안 800, 상대 직전 제안 801 — 사이에 정수가 없다. 단가는 못 바꾸고(800·801 둘 다 400) 날짜만 바꿀 수 있다
		adjust(buyer, id, 800, "20991201", 1).andExpect(status().isBadRequest()).andExpect(jsonPath("$.fields.orderUnitPrice").exists());
		adjust(buyer, id, 801, "20991201", 1).andExpect(status().isOk())
			.andExpect(jsonPath("$.data.orderUnitPrice").value(801)).andExpect(jsonPath("$.data.adjustCount").value(2));
	}

	@Test
	@DisplayName("날짜만 조정(단가 그대로)은 범위 검사 없이 통과하고, 단가·날짜가 모두 그대로면 400")
	void dateOnlyAdjustmentSkipsRange() throws Exception {
		String id = quoted(1);
		// 800 은 상대 직전 제안(구매자 요청)이라 단가로는 양 끝에 걸리지만, 단가를 안 바꾸는 날짜 조정이므로 된다
		adjust(seller, id, 800, "20991201", 0).andExpect(status().isOk()).andExpect(jsonPath("$.data.orderUnitPrice").value(800));
		adjust(buyer, id, 800, "20991201", 1).andExpect(status().isBadRequest()).andExpect(jsonPath("$.fields.orderUnitPrice").exists());
	}

	@Test
	@DisplayName("거절 뒤 재요청한 새 협상은 새 줄을 기준으로 한다 — 이전 협상의 줄이 범위에 섞이지 않는다")
	void rangeUsesLatestNegotiation() throws Exception {
		String id = quoted(1);
		adjust(seller, id, 900, "20991130", 0).andExpect(status().isOk());
		reply(buyer, id, "reject", 1).andExpect(status().isOk());
		// 새 협상: 구매자가 600 으로 다시 요청 (이전 협상의 조정회수 0 줄은 단가 800)
		quotes(buyer, item(uid(sellerId), REG_A, 600, 1, "20991130")).andExpect(status().isCreated());
		adjust(seller, id, 700, "20991130", 0).andExpect(status().isOk());

		// 구매자의 범위 = (내 직전 제안 600, 상대 직전 제안 700). 이전 협상의 800 이 섞이면 650 이 막힌다
		adjust(buyer, id, 650, "20991130", 1).andExpect(status().isOk()).andExpect(jsonPath("$.data.orderUnitPrice").value(650));
	}

	@Test
	@DisplayName("이력에 내 직전 제안 줄이 없는 진행 중 협상은 상대 쪽 끝만 적용한다 (이력 도입 전부터 있던 협상)")
	void withoutHistoryOnlyCounterpartEndApplies() throws Exception {
		String id = quoted(1);
		// 구매자 차례(조정회수 1)이고 판매자의 제안이 900 인 협상인데 이력이 없다
		jdbc.update("update trd_trade_info set adjust_count = 1, order_unit_price = 900 where trade_id = ?", id);
		jdbc.update("delete from trd_trade_history where trade_id = ?", id);

		adjust(buyer, id, 900, "20991130", 1).andExpect(status().isBadRequest());
		adjust(buyer, id, 950, "20991130", 1).andExpect(status().isBadRequest());
		adjust(buyer, id, 500, "20991130", 1).andExpect(status().isOk()).andExpect(jsonPath("$.data.orderUnitPrice").value(500));
	}

	@Test
	@DisplayName("응답에 직전 제안(단가·납품희망일)과 다음에 조정할 사람의 허용 범위(양 끝 제외)가 담긴다 (2026-12-02)")
	void responseCarriesPreviousOfferAndRange() throws Exception {
		String id = quoted(1);
		// 판매자 첫 차례(조정회수 0): 비교할 직전 값은 없고, 범위 = 내 직전 제안(등록단가 1000)과 구매자 요청 800 사이
		mvc.perform(get("/api/v1/trades?role=seller&active=true").cookie(seller)).andExpect(status().isOk())
			.andExpect(jsonPath("$.data.items[0].previousUnitPrice").isEmpty())
			.andExpect(jsonPath("$.data.items[0].previousReqDeliDate").isEmpty())
			.andExpect(jsonPath("$.data.items[0].adjustLow").value(800))
			.andExpect(jsonPath("$.data.items[0].adjustHigh").value(1000));

		// 판매자가 900 으로 조정 → 구매자 차례: 직전 제안은 구매자 요청 800, 범위는 (800, 900)
		adjust(seller, id, 900, "20991201", 0).andExpect(status().isOk())
			.andExpect(jsonPath("$.data.previousUnitPrice").value(800))
			.andExpect(jsonPath("$.data.previousReqDeliDate").value("20991130"))
			.andExpect(jsonPath("$.data.adjustLow").value(800))
			.andExpect(jsonPath("$.data.adjustHigh").value(900));
		mvc.perform(get("/api/v1/trades?role=buyer&active=true").cookie(buyer)).andExpect(status().isOk())
			.andExpect(jsonPath("$.data.items[0].previousUnitPrice").value(800))
			.andExpect(jsonPath("$.data.items[0].adjustLow").value(800))
			.andExpect(jsonPath("$.data.items[0].adjustHigh").value(900));

		// 구매자 850 → 판매자 차례(조정회수 2): 내 직전 제안은 판매자 900, 상대는 850
		adjust(buyer, id, 850, "20991201", 1).andExpect(status().isOk())
			.andExpect(jsonPath("$.data.previousUnitPrice").value(900))
			.andExpect(jsonPath("$.data.adjustLow").value(850))
			.andExpect(jsonPath("$.data.adjustHigh").value(900));

		// 3번째 조정 뒤에는 수락·거절만 남아 범위가 없다
		adjust(seller, id, 870, "20991201", 2).andExpect(status().isOk())
			.andExpect(jsonPath("$.data.previousUnitPrice").value(850))
			.andExpect(jsonPath("$.data.adjustLow").isEmpty())
			.andExpect(jsonPath("$.data.adjustHigh").isEmpty());
		reply(buyer, id, "accept", 3).andExpect(status().isOk())
			.andExpect(jsonPath("$.data.previousUnitPrice").value(850))
			.andExpect(jsonPath("$.data.adjustLow").isEmpty());
	}

	@Test
	@DisplayName("판매자→구매자→판매자 3번 조정하면 끝. 4번째는 409, 구매자는 수락할 수 있다")
	void turnsAlternateUpToThree() throws Exception {
		String id = quoted(1);
		adjust(seller, id, 900, "20991130", 0).andExpect(status().isOk())
			.andExpect(jsonPath("$.data.adjustCount").value(1))
			.andExpect(jsonPath("$.data.orderUnitPrice").value(900))
			.andExpect(jsonPath("$.data.tradeStats").value("quoteRequested"));
		adjust(buyer, id, 850, "20991201", 1).andExpect(status().isOk()).andExpect(jsonPath("$.data.adjustCount").value(2));
		adjust(seller, id, 870, "20991201", 2).andExpect(status().isOk()).andExpect(jsonPath("$.data.adjustCount").value(3));
		adjust(buyer, id, 860, "20991201", 3).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("QUOTE_ADJUST_LIMIT"));
		assertThat(column(id, "order_unit_price")).isEqualTo(870);
		assertThat(column(id, "req_deli_date")).isEqualTo("20991201");
		assertThat(column(id, "order_quantity")).isEqualTo(1);
		assertThat(stockOf(REG_A)).isEqualTo(10);
		reply(buyer, id, "accept", 3).andExpect(status().isOk()).andExpect(jsonPath("$.data.tradeStats").value("quoteAccepted"));
	}

	@Test
	@DisplayName("차례가 아닌 당사자는 조정·수락·거절 403, 남은 404")
	void onlyTurnOwnerActs() throws Exception {
		String id = quoted(1);
		Cookie stranger = cookieOf(newUser("adjstranger", "01055550003"));
		for (int count = 0; count <= 3; count++) {
			setCount(id, count);
			Cookie other = count % 2 == 0 ? buyer : seller;
			adjust(other, id, 900, "20991130", count).andExpect(status().isForbidden());
			reply(other, id, "accept", count).andExpect(status().isForbidden());
			reply(other, id, "reject", count).andExpect(status().isForbidden());
			adjust(stranger, id, 900, "20991130", count).andExpect(status().isNotFound());
			reply(stranger, id, "accept", count).andExpect(status().isNotFound());
		}
		assertThat(column(id, "trade_stats")).isEqualTo("견적요청");
		assertThat(stockOf(REG_A)).isEqualTo(10);
		setCount(id, 1);
		reply(buyer, id, "reject", 1).andExpect(status().isOk()).andExpect(jsonPath("$.data.tradeStats").value("quoteRejected"));
	}

	@Test
	@DisplayName("값 규칙: 단가 1~등록단가, 지난 날짜 불가, 둘 다 같으면 400. 단가만·날짜만 바꾸는 건 된다")
	void valueRules() throws Exception {
		String id = quoted(1);
		adjust(seller, id, 0, "20991130", 0).andExpect(status().isBadRequest()).andExpect(jsonPath("$.fields.orderUnitPrice").exists());
		adjust(seller, id, 1001, "20991130", 0).andExpect(status().isBadRequest()).andExpect(jsonPath("$.fields.orderUnitPrice").exists());
		adjust(seller, id, 900, "20000101", 0).andExpect(status().isBadRequest()).andExpect(jsonPath("$.fields.reqDeliDate").exists());
		adjust(seller, id, 800, "20991130", 0).andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.fields.orderUnitPrice").value("단가나 납품희망일을 바꿔 주세요."));
		// 표기만 다른 같은 날짜도 변화가 아니다
		adjust(seller, id, 800, "2099-11-30", 0).andExpect(status().isBadRequest());
		assertThat(column(id, "adjust_count")).isEqualTo(0);
		// 범위(양 끝 제외)는 별도 테스트 — 여기선 값 규칙만. 등록단가 1000 은 판매자의 직전 제안이라 이제 단가로는 못 낸다
		adjust(seller, id, 1000, "20991130", 0).andExpect(status().isBadRequest());
		adjust(seller, id, 900, "20991130", 0).andExpect(status().isOk());
		adjust(buyer, id, 900, "2099-12-05", 1).andExpect(status().isOk()).andExpect(jsonPath("$.data.reqDeliDate").value("20991205"));
	}

	@Test
	@DisplayName("요청 때 날짜가 지났으면 단가만 바꾼 조정은 날짜 칸 오류")
	void pastDateMustBeReplaced() throws Exception {
		String id = quoted(1);
		jdbc.update("update trd_trade_info set req_deli_date = '20000101' where trade_id = ?", id);
		adjust(seller, id, 900, "20000101", 0).andExpect(status().isBadRequest()).andExpect(jsonPath("$.fields.reqDeliDate").exists());
	}

	@Test
	@DisplayName("낡은 횟수로 수락·거절·조정하면 409 — 재고를 묶지 않는다")
	void staleCountConflicts() throws Exception {
		String id = quoted(1);
		setCount(id, 2);
		reply(seller, id, "accept", 0).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TRADE_NOT_PENDING"));
		reply(seller, id, "reject", 0).andExpect(status().isConflict());
		adjust(seller, id, 900, "20991130", 0).andExpect(status().isConflict());
		assertThat(column(id, "trade_stats")).isEqualTo("견적요청");
		assertThat(stockOf(REG_A)).isEqualTo(10);
	}

	@Test
	@DisplayName("횟수가 같아도 본 단가·수량·날짜가 다르면 수락 409 — 거래ID 가 다시 쓰이거나 새 협상이 된 경우")
	void acceptWithUnseenTermsConflicts() throws Exception {
		String id = quoted(2);
		for (String seen : new String[] { TurnBodies.of(0, 900, 2, "20991130"), TurnBodies.of(0, 800, 1, "20991130"),
				TurnBodies.of(0, 800, 2, "20991201") }) {
			replyWith(seller, id, "accept", seen).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TRADE_NOT_PENDING"));
		}
		assertThat(column(id, "trade_stats")).isEqualTo("견적요청");
		assertThat(stockOf(REG_A)).isEqualTo(10);
		replyWith(seller, id, "accept", TurnBodies.of(0, 800, 2, "2099-11-30")).andExpect(status().isOk());
	}

	@Test
	@DisplayName("취소도 화면에서 본 상태·횟수가 다르면 409 — 대기 화면의 판매자 취소가 방금 수락된 거래를 지우지 않는다")
	void staleCancelKeepsAcceptedQuote() throws Exception {
		String id = quoted(1);
		adjust(seller, id, 900, "20991130", 0).andExpect(status().isOk());
		reply(buyer, id, "accept", 1).andExpect(status().isOk());
		cancelSeen(seller, id, "quoteRequested", 1).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TRADE_NOT_PENDING"));
		assertThat(column(id, "trade_stats")).isEqualTo("견적수락");
		assertThat(stockOf(REG_A)).isEqualTo(9);
		cancelSeen(seller, id, "quoteAccepted", 0).andExpect(status().isConflict());
		cancelSeen(seller, id, "quoteAccepted", 1).andExpect(status().isNoContent());
		assertThat(stockOf(REG_A)).isEqualTo(10);
	}

	@Test
	@DisplayName("내 판매글의 처리할 건수는 구매자 차례 견적을 빼고 센다")
	void pendingCountsSkipBuyerTurn() throws Exception {
		String id = quoted(1);
		var counts = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/trades/pending-counts").cookie(seller);
		mvc.perform(counts).andExpect(jsonPath("$.data['" + REG_A + "']").value(1));
		adjust(seller, id, 900, "20991130", 0).andExpect(status().isOk());
		mvc.perform(counts).andExpect(jsonPath("$.data['" + REG_A + "']").doesNotExist());
		adjust(buyer, id, 850, "20991130", 1).andExpect(status().isOk());
		mvc.perform(counts).andExpect(jsonPath("$.data['" + REG_A + "']").value(1));
	}

	@Test
	@DisplayName("같은 조정을 동시에 두 번 보내면 하나만 성공하고 횟수는 1")
	void concurrentAdjustCountsOnce() throws Exception {
		String id = quoted(1);
		CountDownLatch start = new CountDownLatch(1);
		ExecutorService pool = Executors.newFixedThreadPool(2);
		var first = pool.submit(() -> {
			start.await();
			return adjust(seller, id, 900, "20991130", 0).andReturn().getResponse().getStatus();
		});
		var second = pool.submit(() -> {
			start.await();
			return adjust(seller, id, 900, "20991130", 0).andReturn().getResponse().getStatus();
		});
		start.countDown();
		int a = first.get();
		int b = second.get();
		pool.shutdown();
		assertThat(a == 200 ^ b == 200).isTrue();
		// 진 쪽은 읽은 시점에 따라 409(낡은 횟수) 또는 403(이미 상대 차례)
		assertThat(a == 200 ? b : a).isIn(403, 409);
		assertThat(column(id, "adjust_count")).isEqualTo(1);
	}

	@Test
	@DisplayName("구매자가 수락해도 재고를 예약한다. 부족하면 409, 이어서 [구매]하면 마지막 조정 단가")
	void buyerAcceptReservesStock() throws Exception {
		String id = quoted(4);
		adjust(seller, id, 900, "20991130", 0).andExpect(status().isOk());
		jdbc.update("update trd_prod_reg set stock_quantity = 3 where reg_date = ?", REG_A);
		reply(buyer, id, "accept", 1).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TRADE_OUT_OF_STOCK"));
		jdbc.update("update trd_prod_reg set stock_quantity = 10 where reg_date = ?", REG_A);
		reply(buyer, id, "accept", 1).andExpect(status().isOk());
		assertThat(stockOf(REG_A)).isEqualTo(6);
		mvc.perform(post("/api/v1/trades/" + id + "/purchase").cookie(buyer).contentType(MediaType.APPLICATION_JSON)
				.content("{\"orderQuantity\":4,\"reqDeliDate\":\"2099-11-30\"}"))
			.andExpect(status().isOk()).andExpect(jsonPath("$.data.orderUnitPrice").value(900));
	}

	@Test
	@DisplayName("협상 중 취소: 구매자는 언제나, 판매자는 조정을 보낸 뒤(홀수 차례)에만")
	void cancelByTurn() throws Exception {
		String id = quoted(1);
		cancel(seller, id).andExpect(status().isForbidden());
		setCount(id, 2);
		cancel(seller, id).andExpect(status().isForbidden());
		setCount(id, 1);
		cancel(seller, id).andExpect(status().isNoContent());
		assertThat(tradeCount()).isZero();

		String again = quoted(1);
		setCount(again, 1);
		cancel(buyer, again).andExpect(status().isNoContent());
		assertThat(tradeCount()).isZero();
	}

	@Test
	@DisplayName("판매자 취소는 읽은 횟수 그대로일 때만 지운다 — 그 사이 구매자가 조정하면 행이 남는다")
	void staleSellerCancelKeepsRow() throws Exception {
		String id = quoted(1);
		setCount(id, 2);
		Integer deleted = new TransactionTemplate(txManager).execute(s -> tradeRepository.deletePendingQuote(id, 1));
		assertThat(deleted).isZero();
		assertThat(tradeCount()).isEqualTo(1);
	}

	@Test
	@DisplayName("횟수가 비어 있는 행은 0 — 판매자 차례이고 조정하면 1")
	void nullAdjustCountIsZero() throws Exception {
		String id = quoted(1);
		setCount(id, null);
		adjust(seller, id, 900, "20991130", 0).andExpect(status().isOk()).andExpect(jsonPath("$.data.adjustCount").value(1));
		assertThat(column(id, "adjust_count")).isEqualTo(1);
	}


	/** 요청·주소의 판매자 키는 공개용 uid (2026-12-02) — DB 칸·소유자 비교는 로그인 아이디 그대로 */
	private String uid(String loginId) {
		return jdbc.queryForObject("select uid from trd_user_info where user_id = ?", String.class, loginId);
	}
}
