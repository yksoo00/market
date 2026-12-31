package com.company.market.trade.controller;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import com.company.market.TestInfraConfiguration;
import com.company.market.common.auth.AuthCookies;
import com.company.market.common.auth.JwtProvider;
import com.company.market.common.crypto.PiiHasher;
import com.company.market.common.mail.Mailer;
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
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 견적·거래 단계마다 상대에게 가는 메일 (스펙 2026-10-20 "메일") */
@Import({ TestInfraConfiguration.class, TradeMailTest.RecordingMailerConfig.class })
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class TradeMailTest {

	record Sent(String to, String subject, String body) {
	}

	/** 보낸 메일을 모은다. fail=true 면 SMTP 오류처럼 던진다 */
	static class RecordingMailer implements Mailer {

		final List<Sent> sent = new CopyOnWriteArrayList<>();

		volatile boolean fail;

		@Override
		public void send(String to, String subject, String body) {
			if (fail) {
				throw new IllegalStateException("SMTP down");
			}
			sent.add(new Sent(to, subject, body));
		}

	}

	@TestConfiguration
	static class RecordingMailerConfig {

		@Bean
		@Primary
		RecordingMailer recordingMailer() {
			return new RecordingMailer();
		}

	}

	static final String REG = "20261020110000";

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
	RecordingMailer mailer;

	String sellerId;

	String buyerId;

	Cookie seller;

	Cookie buyer;

	@BeforeEach
	void setUp() {
		cleanUp();
		mailer.sent.clear();
		mailer.fail = false;
		sellerId = newUser("mailseller", "01033330001");
		buyerId = newUser("mailbuyer", "01033330002");
		seller = new Cookie(AuthCookies.ACCESS, jwtProvider.createAccessToken(sellerId));
		buyer = new Cookie(AuthCookies.ACCESS, jwtProvider.createAccessToken(buyerId));
		productRepository.saveAndFlush(Product.builder().prodId("MAILAPI01").majorCategory("P01").middleCategory("Q01").minorCategory("R001")
			.prodName("서버 R740").prodBrand("Dell").regDate(REG).build());
		listingRepository.saveAndFlush(Listing.builder().userId(sellerId).regDate(REG).prodId("MAILAPI01")
			.tradeType("등록").prodState("미개봉").salesUnitPrice(1000).salesQuantity(10).stockQuantity(10)
			.minOrderQuantity(1).orderUnit(1).deliveryDate("2099-12-31").build());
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

	private ResultActions quote(int price) throws Exception {
		return mvc.perform(post("/api/v1/trades/quotes").cookie(buyer).contentType(MediaType.APPLICATION_JSON)
			.content("""
					{"items":[{"sellerId":"%s","regDate":"%s","orderUnitPrice":%d,"orderQuantity":1,"reqDeliDate":"2099-12-31"}]}
					""".formatted(uid(sellerId), REG, price)));
	}

	private String quoteId() {
		return jdbc.queryForObject("select trade_id from trd_trade_info where trade_type = '견적조정'", String.class);
	}

	private ResultActions purchase() throws Exception {
		return mvc.perform(post("/api/v1/trades").cookie(buyer).contentType(MediaType.APPLICATION_JSON)
			.content("{\"sellerId\":\"%s\",\"regDate\":\"%s\",\"orderQuantity\":2,\"reqDeliDate\":\"2099-12-31\",\"seenUnitPrice\":1000}".formatted(uid(sellerId), REG)));
	}

	private String purchaseId() {
		return jdbc.queryForObject("select trade_id from trd_trade_info where trade_type = '거래'", String.class);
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

	// ---- 판매완료 때 대기 견적 종료 (2026-12-03) ----

	/** 다른 구매자가 수량만큼 구매요청하고 거래 ID 를 돌려준다 (재고 10 매물) */
	private String otherPurchase(Cookie other, int quantity) throws Exception {
		mvc.perform(post("/api/v1/trades").cookie(other).contentType(MediaType.APPLICATION_JSON)
			.content("{\"sellerId\":\"%s\",\"regDate\":\"%s\",\"orderQuantity\":%d,\"reqDeliDate\":\"2099-12-31\",\"seenUnitPrice\":1000}"
				.formatted(uid(sellerId), REG, quantity)))
			.andExpect(status().isCreated());
		return jdbc.queryForObject("select max(trade_id) from trd_trade_info where trade_type = '거래'", String.class);
	}

	private Cookie otherBuyer() {
		return new Cookie(AuthCookies.ACCESS, jwtProvider.createAccessToken(newUser("mailbuyer2", "01033330003")));
	}

	private String quoteStats() {
		return jdbc.queryForObject("select trade_stats from trd_trade_info where trade_type = '견적조정'", String.class);
	}

	@Test
	@DisplayName("확정으로 판매완료가 되면 대기 견적은 견적거절이 되고 이력에 남으며 구매자에게 판매 완료 메일 1통")
	void soldOutClosesPendingQuotes() throws Exception {
		quote(900).andExpect(status().isCreated());
		String quoteId = quoteId();
		Cookie other = otherBuyer();
		String purchase = otherPurchase(other, 10);
		mailer.sent.clear();

		action(other, purchase, "complete").andExpect(status().isOk());

		assertThat(quoteStats()).isEqualTo("견적거절");
		// 진행 내역에는 누가 거절한 것처럼 나오지 않는다
		mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/trades/" + quoteId + "/trail").cookie(buyer))
			.andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.data[-1].action").value("soldOut"))
			.andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.data[-1].actor").value(org.hamcrest.Matchers.nullValue()));
		// 구매자 목록은 판매완료를 알려 [재요청]을 감출 수 있다
		mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/trades?role=buyer").cookie(buyer))
			.andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.data.items[0].listingCompleted").value(true));
		assertThat(jdbc.queryForObject("select count(*) from trd_trade_history where trade_id = ? and trade_stats = '판매완료종료'",
				Integer.class, quoteId)).isEqualTo(1);
		assertThat(mailer.sent).filteredOn(m -> m.to().equals("mailbuyer@example.com")).singleElement().satisfies(m -> {
			assertThat(m.subject()).contains("판매 완료");
			assertThat(m.body()).contains("판매자가 거절한 것이 아니에요").contains("/my/activity?tab=purchases");
		});
	}

	@Test
	@DisplayName("재고가 남는 확정은 대기 견적을 건드리지 않는다")
	void confirmWithStockLeftKeepsQuote() throws Exception {
		quote(900).andExpect(status().isCreated());
		Cookie other = otherBuyer();
		action(other, otherPurchase(other, 5), "complete").andExpect(status().isOk());
		assertThat(quoteStats()).isEqualTo("견적요청");
	}

	@Test
	@DisplayName("재고가 0 이어도 아직 묶인 다른 구매요청이 있으면 대기 견적을 그대로 둔다 — 취소되면 재고가 돌아온다")
	void confirmWithOtherHoldKeepsQuote() throws Exception {
		quote(900).andExpect(status().isCreated());
		Cookie other = otherBuyer();
		String first = otherPurchase(other, 5);
		jdbc.update("update trd_trade_info set trade_id = '26010100001' where trade_id = ?", first);
		otherPurchase(other, 5);
		action(other, "26010100001", "complete").andExpect(status().isOk());
		assertThat(quoteStats()).isEqualTo("견적요청");
	}

	@Test
	@DisplayName("견적 요청 → 판매자에게 1통 (상품명·희망단가). 400 으로 롤백된 요청엔 0통")
	void quoteRequestMailsSeller() throws Exception {
		quote(1001).andExpect(status().isBadRequest());
		assertThat(mailer.sent).isEmpty();

		quote(900).andExpect(status().isCreated());
		assertThat(mailer.sent).singleElement().satisfies(m -> {
			assertThat(m.to()).isEqualTo("mailseller@example.com");
			assertThat(m.subject()).contains("견적 요청");
			assertThat(m.body()).contains("서버 R740").contains("900").contains("/my/activity?tab=requests");
			assertThat(m.body()).doesNotContain("mailbuyer@example.com");
		});
	}

	@Test
	@DisplayName("수락·거절 → 구매자에게 1통, 제목으로 구분")
	void replyMailsBuyer() throws Exception {
		quote(900);
		action(seller, quoteId(), "accept").andExpect(status().isOk());
		assertThat(mailer.sent.get(1).to()).isEqualTo("mailbuyer@example.com");
		assertThat(mailer.sent.get(1).subject()).contains("수락");
		assertThat(mailer.sent.get(1).body()).contains("/my/activity?tab=purchases");

		jdbc.update("delete from trd_trade_info");
		mailer.sent.clear();
		quote(800);
		action(seller, quoteId(), "reject").andExpect(status().isOk());
		assertThat(mailer.sent.get(1).to()).isEqualTo("mailbuyer@example.com");
		assertThat(mailer.sent.get(1).subject()).contains("거절");
	}

	private void adjust(Cookie who, String tradeId, int price, int count) throws Exception {
		mvc.perform(post("/api/v1/trades/" + tradeId + "/adjust").cookie(who).contentType(MediaType.APPLICATION_JSON)
				.content("{\"orderUnitPrice\":%d,\"reqDeliDate\":\"2099-12-31\",\"adjustCount\":%d}".formatted(price, count)))
			.andExpect(status().isOk());
	}

	@Test
	@DisplayName("조정 → 상대에게 1통. 바뀐 항목만 이전 → 새 값")
	void adjustMailsOtherSideWithOldAndNew() throws Exception {
		quote(900);
		mailer.sent.clear();
		adjust(seller, quoteId(), 950, 0);
		assertThat(mailer.sent).singleElement().satisfies(m -> {
			assertThat(m.to()).isEqualTo("mailbuyer@example.com");
			assertThat(m.subject()).contains("견적 조정");
			assertThat(m.body()).contains("(조정 1/3)").contains("단가: 900원 → 950원").containsPattern("(?m)^납품희망일: 2099-12-31$")
				.contains("/my/activity?tab=purchases");
		});

		mailer.sent.clear();
		adjust(buyer, quoteId(), 930, 1);
		assertThat(mailer.sent).singleElement().satisfies(m -> {
			assertThat(m.to()).isEqualTo("mailseller@example.com");
			assertThat(m.body()).contains("(조정 2/3)").contains("950원 → 930원").contains("/my/activity?tab=requests");
		});
	}

	@Test
	@DisplayName("구매자가 수락·거절하면 판매자에게 1통, 판매자용 문구")
	void buyerReplyMailsSeller() throws Exception {
		quote(900);
		adjust(seller, quoteId(), 950, 0);
		mailer.sent.clear();
		action(buyer, quoteId(), "accept").andExpect(status().isOk());
		assertThat(mailer.sent).singleElement().satisfies(m -> {
			assertThat(m.to()).isEqualTo("mailseller@example.com");
			assertThat(m.body()).contains("견적단가(950원)").contains("수량을 묶어 뒀어요").doesNotContain("[구매]하거나")
				.contains("/my/activity?tab=requests");
		});

		jdbc.update("delete from trd_trade_info");
		quote(900);
		adjust(seller, quoteId(), 950, 0);
		mailer.sent.clear();
		action(buyer, quoteId(), "reject").andExpect(status().isOk());
		assertThat(mailer.sent).singleElement().satisfies(m -> {
			assertThat(m.to()).isEqualTo("mailseller@example.com");
			assertThat(m.body()).contains("견적단가: 950원").contains("받은 요청: ").contains("/my/activity?tab=requests");
		});
	}

	@Test
	@DisplayName("견적 메일에는 견적단가·납품희망일을 쓴다")
	void quoteMailsShowPriceAndDate() throws Exception {
		quote(900);
		assertThat(mailer.sent.getLast().body()).contains("납품희망일: 2099-12-31").contains("수락·조정·거절");
		action(seller, quoteId(), "accept");
		assertThat(mailer.sent.getLast().body()).contains("견적단가(900원)").contains("납품희망일: 2099-12-31").doesNotContain("희망단가");
		action(seller, quoteId(), "cancel").andExpect(status().isNoContent());
		assertThat(mailer.sent.getLast().body()).contains("견적단가: 900원").doesNotContain("희망단가");
		quote(800);
		action(seller, quoteId(), "reject").andExpect(status().isOk());
		assertThat(mailer.sent.getLast().body()).contains("견적단가: 800원").contains("납품희망일: 2099-12-31").doesNotContain("희망단가");
	}

	@Test
	@DisplayName("수락된 견적 취소 → 취소한 쪽의 상대에게: 판매자가 취소하면 구매자에게, 구매자가 취소하면 판매자에게 (2026-11-02)")
	void acceptedQuoteCancelMailsTheOtherSide() throws Exception {
		quote(900);
		action(seller, quoteId(), "accept").andExpect(status().isOk());
		mailer.sent.clear();
		action(seller, quoteId(), "cancel").andExpect(status().isNoContent());
		assertThat(mailer.sent).singleElement().satisfies(m -> {
			assertThat(m.to()).isEqualTo("mailbuyer@example.com");
			assertThat(m.subject()).contains("취소");
		});

		quote(800);
		action(seller, quoteId(), "accept").andExpect(status().isOk());
		mailer.sent.clear();
		action(buyer, quoteId(), "cancel").andExpect(status().isNoContent());
		assertThat(mailer.sent).singleElement().satisfies(m -> assertThat(m.to()).isEqualTo("mailseller@example.com"));
	}

	@Test
	@DisplayName("견적 취소 → 판매자, 구매요청 → 판매자, 거래 취소 → 상대, 거래완료 → 둘 다")
	void otherSteps() throws Exception {
		quote(900);
		mailer.sent.clear();
		action(buyer, quoteId(), "cancel").andExpect(status().isNoContent());
		assertThat(mailer.sent).singleElement().satisfies(m -> {
			assertThat(m.to()).isEqualTo("mailseller@example.com");
			assertThat(m.subject()).contains("취소");
		});

		mailer.sent.clear();
		purchase().andExpect(status().isCreated());
		assertThat(mailer.sent).singleElement().satisfies(m -> assertThat(m.to()).isEqualTo("mailseller@example.com"));

		mailer.sent.clear();
		action(seller, purchaseId(), "cancel").andExpect(status().isNoContent());
		assertThat(mailer.sent).singleElement().satisfies(m -> assertThat(m.to()).isEqualTo("mailbuyer@example.com"));

		purchase();
		mailer.sent.clear();
		action(buyer, purchaseId(), "complete").andExpect(status().isOk());
		assertThat(mailer.sent).extracting(Sent::to).containsExactlyInAnyOrder("mailseller@example.com", "mailbuyer@example.com");
	}

	@Test
	@DisplayName("무료나눔 거래완료 메일은 판매자가 전달을 마쳤다고 알린다 — '구매자가 거래완료를 눌러' 문구가 아니다 (이슈 44)")
	void freeShareConfirmMail() throws Exception {
		jdbc.update("update trd_prod_reg set sales_unit_price = 0 where user_id = ?", sellerId);
		mvc.perform(post("/api/v1/trades").cookie(buyer).contentType(MediaType.APPLICATION_JSON)
			.content("{\"sellerId\":\"%s\",\"regDate\":\"%s\",\"orderQuantity\":1,\"reqDeliDate\":\"2099-12-31\",\"seenUnitPrice\":0}".formatted(uid(sellerId), REG)))
			.andExpect(status().isCreated());
		mailer.sent.clear();

		action(seller, purchaseId(), "complete").andExpect(status().isOk());

		assertThat(mailer.sent).extracting(Sent::to).contains("mailbuyer@example.com");
		assertThat(mailer.sent).allSatisfy(m -> {
			assertThat(m.subject()).contains("나눔");
			assertThat(m.body()).contains("판매자가 전달을 완료했어요").doesNotContain("구매자가 거래완료");
		});
	}

	@Test
	@DisplayName("메일이 실패해도 요청은 성공으로 남는다")
	void mailFailureDoesNotFailRequest() throws Exception {
		mailer.fail = true;
		quote(900).andExpect(status().isCreated());
		assertThat(jdbc.queryForObject("select count(*) from trd_trade_info", Integer.class)).isEqualTo(1);
	}

	@Test
	@DisplayName("이메일이 없는 상대는 건너뛴다")
	void skipsUserWithoutEmail() throws Exception {
		jdbc.update("update trd_user_info set user_email = null where user_id = ?", sellerId);
		quote(900).andExpect(status().isCreated());
		assertThat(mailer.sent).isEmpty();
	}


	/** 요청·주소의 판매자 키는 공개용 uid (2026-12-02) — DB 칸·소유자 비교는 로그인 아이디 그대로 */
	private String uid(String loginId) {
		return jdbc.queryForObject("select uid from trd_user_info where user_id = ?", String.class, loginId);
	}
}
