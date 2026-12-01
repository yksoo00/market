package com.company.market;

import javax.sql.DataSource;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

/** 상품상태 3종 변환(V202611301200). 앱 스키마와 섞이지 않게 별도 스키마에 직전 버전까지 올리고 옛 값을 넣은 뒤 적용한다 */
@Import(TestInfraConfiguration.class)
@SpringBootTest
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ProdStateMigrationTest {

	private static final String SCHEMA = "statetest";

	private static final String[] OLD = { "신품", "신품대비 70%", "신품대비 50% 미만", "양호" };

	@Autowired
	DataSource dataSource;

	JdbcTemplate jdbc;

	@BeforeAll
	void migrateWithOldData() {
		jdbc = new JdbcTemplate(dataSource);
		flyway("202611301100").migrate();
		for (int i = 0; i < OLD.length; i++) {
			jdbc.update("""
					insert into statetest.trd_prod_reg (user_id, reg_date, prod_id, trade_type, prod_state, sales_unit_price,
						sales_quantity, prov_date)
					values ('UP261001001', ?, 'P1', '등록', ?, 1000, 10, '20261020')
					""", "2026101510000" + i, OLD[i]);
			jdbc.update("""
					insert into statetest.trd_trade_info (user_id, trade_id, trade_type, seller_id, prod_reg_date, prod_id, prod_state,
						order_unit_price, order_quantity, prov_date, req_deli_date, trade_stats)
					values ('UP261001002', ?, '거래', 'UP261001001', ?, 'P1', ?, 1000, 1, '20261020', '20261025', '구매요청')
					""", "T" + i, "2026101510000" + i, OLD[i]);
			jdbc.update("""
					insert into statetest.trd_cart_info (user_id, trade_id, ser_no, prod_date, prod_name, prod_no, prod_spec_info, prod_state,
						prov_date, order_unit_price, order_quantity, req_deli_date, reg_date)
					values ('UP261001002', ?, 1, ?, '상품', 'P1', '', ?, '20261020', 1000, 1, '20261025', '20261016090000')
					""", "T" + i, "2026101510000" + i, OLD[i]);
		}
		flyway(null).migrate();
	}

	private Flyway flyway(String target) {
		var config = Flyway.configure().dataSource(dataSource).schemas(SCHEMA).locations("classpath:db/migration");
		if (target != null) {
			config.target(target);
		}
		return config.load();
	}

	@AfterAll
	void dropSchema() {
		jdbc.execute("drop schema " + SCHEMA + " cascade");
	}

	@Test
	@DisplayName("신품은 단순 개봉, 신품대비는 중고, 그 밖의 옛 글은 그대로 — 매물·거래·장바구니 세 테이블")
	void convertsThreeTables() {
		for (String[] t : new String[][] { { "trd_prod_reg", "reg_date" }, { "trd_trade_info", "trade_id" }, { "trd_cart_info", "trade_id" } }) {
			assertThat(jdbc.queryForList("select prod_state from statetest." + t[0] + " order by " + t[1], String.class)).as(t[0])
				.containsExactly("단순 개봉", "중고", "중고", "양호");
		}
	}

}
