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

/**
 * 거래이력 칸 추가(V202612021000)가 값이 든 행에서도 되는지 — 직전 버전까지 올려 행을 넣고 나머지를 적용한다.
 * 앱 스키마와 섞이지 않게 별도 스키마(historycolstest)를 쓴다.
 */
@Import(TestInfraConfiguration.class)
@SpringBootTest
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class TradeHistoryColumnsMigrationTest {

	private static final String SCHEMA = "historycolstest";

	@Autowired
	DataSource dataSource;

	JdbcTemplate jdbc;

	@BeforeAll
	void migrateWithPopulatedRows() {
		jdbc = new JdbcTemplate(dataSource);
		flyway("202612010900").migrate();
		// 확인할 칸만 보면 되므로 PK 가 아닌 NOT NULL 칸은 이 스키마에서만 푼다
		for (String table : new String[] { "trd_trade_info", "trd_trade_history" }) {
			for (String column : jdbc.queryForList("""
					select column_name from information_schema.columns c
					 where table_schema = ? and table_name = ? and is_nullable = 'NO'
					   and column_name not in (
					       select k.column_name from information_schema.key_column_usage k
					         join information_schema.table_constraints t using (constraint_schema, constraint_name)
					        where t.constraint_type = 'PRIMARY KEY' and k.table_schema = c.table_schema and k.table_name = c.table_name)
					""", String.class, SCHEMA, table)) {
				jdbc.execute("alter table " + SCHEMA + "." + table + " alter column " + column + " drop not null");
			}
		}
		jdbc.update("insert into historycolstest.trd_trade_info (user_id, trade_id, reg_date) values ('UT000000001', '26120200001', '20261201093000')");
		jdbc.update("insert into historycolstest.trd_trade_info (user_id, trade_id, reg_date) values ('UT000000001', '26120200002', null)");
		jdbc.update("insert into historycolstest.trd_trade_history (user_id, trade_id, trade_date) values ('UT000000001', '26120200001', '20261201100000')");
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
	@DisplayName("기존 거래정보의 거래일시는 등록일시, 등록일시가 없으면 빈 값")
	void tradeDateCopiesRegDate() {
		var rows = jdbc.queryForList("select trade_date from historycolstest.trd_trade_info order by trade_id");
		assertThat(rows.get(0)).containsEntry("trade_date", "20261201093000");
		assertThat(rows.get(1)).containsEntry("trade_date", null);
	}

	@Test
	@DisplayName("기존 거래이력은 구매확정·조정회수 0, 납품희망일은 빈 값")
	void existingHistoryIsConfirmed() {
		var row = jdbc.queryForMap("select trade_stats, adjust_count, req_deli_date from historycolstest.trd_trade_history");
		assertThat(row).containsEntry("trade_stats", "구매확정").containsEntry("adjust_count", 0).containsEntry("req_deli_date", null);
	}

}
