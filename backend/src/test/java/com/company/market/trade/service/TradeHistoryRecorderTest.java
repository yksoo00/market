package com.company.market.trade.service;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import com.company.market.TestInfraConfiguration;
import com.company.market.common.crypto.PiiHasher;
import com.company.market.trade.domain.TradeInfo;
import com.company.market.trade.domain.TradeStats;
import com.company.market.trade.domain.TradeType;
import com.company.market.trade.repository.TradeHistoryRepository;
import com.company.market.trade.repository.TradeInfoRepository;
import com.company.market.user.domain.User;
import com.company.market.user.domain.UserKind;
import com.company.market.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;

/** 거래 이력 기록기 (계획 2026-12-02) — 시각을 고정해 같은 초 충돌까지 본다 */
@Import(TestInfraConfiguration.class)
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class TradeHistoryRecorderTest {

	/** 2026-12-02 01:00:00 UTC */
	static final Clock FIXED = Clock.fixed(Instant.parse("2026-12-02T01:00:00Z"), ZoneOffset.UTC);

	@Autowired
	TradeInfoRepository trades;

	@Autowired
	TradeHistoryRepository histories;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	UserRepository users;

	@Autowired
	PiiHasher hasher;

	TradeHistoryRecorder recorder;

	String buyerId;

	@BeforeEach
	void setUp() {
		recorder = new TradeHistoryRecorder(histories, jdbc, FIXED);
		buyerId = users.saveAndFlush(User.builder().kind(UserKind.PERSONAL).loginId("recorder1").passwordHash("$2a$12$hash")
			.nickname("recorder1").email("recorder1@example.com").name("홍길동").phone("01012349999")
			.phoneHash(hasher.hash("01012349999")).build()).getLoginId();
	}

	private TradeInfo trade(String tradeId, TradeStats stats) {
		return trades.saveAndFlush(TradeInfo.builder().userId(buyerId).tradeId(tradeId).tradeType(TradeType.QUOTE)
			.sellerId("SELLER00001").prodRegDate("20261201100000").regDate("20261201100000").prodId("PROD000001")
			.provDate("20261210").orderUnitPrice(900).orderQuantity(3).reqDeliDate("20261215").tradeStats(stats).build());
	}

	private List<Map<String, Object>> lines(String tradeId) {
		return jdbc.queryForList("select * from trd_trade_history where trade_id = ? order by trade_date", tradeId);
	}

	@Test
	@DisplayName("한 줄 — 거래정보의 값과 거래상태·조정회수 0 을 쌓고 거래정보 거래일시를 같은 값으로 쓴다")
	void recordsOneLine() {
		TradeInfo trade = trade("26120210001", TradeStats.QUOTE_REQUESTED);

		recorder.record(trade, TradeStats.QUOTE_REQUESTED);

		Map<String, Object> line = lines("26120210001").get(0);
		assertThat(line).containsEntry("user_id", buyerId).containsEntry("trade_date", "20261202010000")
			.containsEntry("trade_stats", "견적요청").containsEntry("trade_type", "견적조정").containsEntry("seller_id", "SELLER00001")
			.containsEntry("prod_id", "PROD000001").containsEntry("trade_unit_price", 900).containsEntry("trade_quantity", 3)
			.containsEntry("trade_amount", 2700).containsEntry("req_deli_date", "20261215").containsEntry("adjust_count", 0);
		assertThat(jdbc.queryForObject("select trade_date from trd_trade_info where trade_id = '26120210001'", String.class))
			.isEqualTo("20261202010000");
	}

	@Test
	@DisplayName("같은 거래가 같은 초에 또 바뀌면 이력은 1초씩 늦춰 쌓고 거래정보 거래일시도 그 값")
	void sameSecondIsShifted() {
		TradeInfo trade = trade("26120210002", TradeStats.QUOTE_REQUESTED);

		recorder.record(trade, TradeStats.QUOTE_REQUESTED);
		recorder.record(trade, TradeStats.QUOTE_ACCEPTED);
		recorder.record(trade, TradeStats.REQUESTED);

		var rows = lines("26120210002");
		assertThat(rows).extracting(r -> r.get("trade_date")).containsExactly("20261202010000", "20261202010001", "20261202010002");
		assertThat(rows).extracting(r -> r.get("trade_stats")).containsExactly("견적요청", "견적수락", "구매요청");
		assertThat(jdbc.queryForObject("select trade_date from trd_trade_info where trade_id = '26120210002'", String.class))
			.isEqualTo("20261202010002");
	}

	@Test
	@DisplayName("취소 줄 — 거래정보 거래일시는 건드리지 않는다 (행이 지워지는 쪽이라)")
	void canceledLineLeavesInfoAlone() {
		TradeInfo trade = trade("26120210003", TradeStats.QUOTE_REQUESTED);

		recorder.recordCanceled(trade);

		assertThat(lines("26120210003")).singleElement().satisfies(l -> assertThat(l).containsEntry("trade_stats", "취소"));
		assertThat(jdbc.queryForObject("select trade_date from trd_trade_info where trade_id = '26120210003'", String.class)).isNull();
	}

}
