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
 * 제조년월 → 제조년월일 변환(V202612010900)이 값이 든 행에서도 되는지 — 직전 버전까지 올려 행을 넣고 나머지를 적용한다.
 * 앱 스키마와 섞이지 않게 별도 스키마(makedatetest)를 쓴다.
 */
@Import(TestInfraConfiguration.class)
@SpringBootTest
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class MakeDateMigrationTest {

	private static final String SCHEMA = "makedatetest";

	@Autowired
	DataSource dataSource;

	JdbcTemplate jdbc;

	@BeforeAll
	void migrateWithPopulatedColumns() {
		jdbc = new JdbcTemplate(dataSource);
		flyway("202611301200").migrate();
		// 변환할 두 칸만 보면 되므로 다른 NOT NULL 칸은 이 스키마에서만 푼다
		for (String table : new String[] { "trd_prod_reg", "trd_trade_info" }) {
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
		insertListing("20261101000001", "202403", 12);
		insertListing("20261101000002", null, null);
		jdbc.update("insert into makedatetest.trd_trade_info (user_id, trade_id) values ('UT000000001', '26110100001')");
		flyway(null).migrate();
	}

	private void insertListing(String regDate, String yearMonth, Integer usePeriod) {
		jdbc.update("insert into makedatetest.trd_prod_reg (user_id, reg_date, prod_id, prod_mufc_ym, use_period) "
				+ "values ('UT000000001', ?, 'MAKEDATE01', ?, ?)", regDate, yearMonth, usePeriod);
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
	@DisplayName("6자리 제조년월은 01 일이 붙고, 빈 값은 빈 채로, 사용월수는 그대로 옮겨진다")
	void convertsValues() {
		var rows = jdbc.queryForList("select make_date, used_month from makedatetest.trd_prod_reg order by reg_date");
		assertThat(rows.get(0)).containsEntry("make_date", "20240301").containsEntry("used_month", 12);
		assertThat(rows.get(1)).containsEntry("make_date", null).containsEntry("used_month", null);
	}

	@Test
	@DisplayName("기존 거래 행의 조정회수는 0")
	void existingTradesStartAtZero() {
		assertThat(jdbc.queryForObject("select adjust_count from makedatetest.trd_trade_info", Integer.class)).isZero();
	}

}
