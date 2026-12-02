package com.company.market;

import java.util.List;
import java.util.Map;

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
 * uid → 로그인 아이디 변환(V202612021100)이 값이 든 행에서도 되는지 — 직전 버전까지 올려 행을 넣고 나머지를 적용한다.
 * 앱 스키마와 섞이지 않게 별도 스키마(userkeytest)를 쓴다.
 */
@Import(TestInfraConfiguration.class)
@SpringBootTest
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class UserKeyMigrationTest {

	private static final String SCHEMA = "userkeytest";

	private static final String[] TABLES = { "trd_user_info", "trd_prod_reg", "trd_trade_info", "trd_cart_info", "trd_trade_history",
			"trd_inquiry", "trd_inquiry_reply" };

	@Autowired
	DataSource dataSource;

	JdbcTemplate jdbc;

	@BeforeAll
	void migrateWithPopulatedKeys() {
		jdbc = new JdbcTemplate(dataSource);
		flyway("202612021000").migrate();
		// 확인할 칸만 보면 되므로 PK 가 아닌 NOT NULL 칸은 이 스키마에서만 푼다
		for (String table : TABLES) {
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
		String s = SCHEMA + ".";
		jdbc.update("insert into " + s + "trd_user_info (uid, user_id) values ('UP261201001', 'keyuser1')");
		jdbc.update("insert into " + s + "trd_user_info (uid, user_id) values ('UP261201002', 'keyuser2')");
		// 같은 사용자의 매물 두 줄과, 사용자가 없는(짝 없는) uid 를 가진 한 줄
		jdbc.update("insert into " + s + "trd_prod_reg (user_id, reg_date, prod_id) values ('UP261201001', '20261201000001', 'KEYPROD01')");
		jdbc.update("insert into " + s + "trd_prod_reg (user_id, reg_date, prod_id) values ('UP261201001', '20261201000002', 'KEYPROD01')");
		jdbc.update("insert into " + s + "trd_prod_reg (user_id, reg_date, prod_id) values ('UP261201999', '20261201000003', 'KEYPROD01')");
		jdbc.update("insert into " + s + "trd_trade_info (user_id, trade_id, seller_id) values ('UP261201002', '26120100001', 'UP261201001')");
		jdbc.update("insert into " + s + "trd_cart_info (user_id, trade_id, ser_no, seller_id) values ('UP261201002', '26120100002', 1, 'UP261201001')");
		jdbc.update("insert into " + s + "trd_trade_history (user_id, trade_id, trade_date, seller_id) values ('UP261201002', '26120100001', '20261201100000', 'UP261201001')");
		jdbc.update("insert into " + s + "trd_inquiry (id, author_uid) values ('00000000-0000-0000-0000-000000000001', 'UP261201001')");
		jdbc.update("insert into " + s + "trd_inquiry_reply (id, inquiry_id, author_uid) values ('00000000-0000-0000-0000-000000000002', "
				+ "'00000000-0000-0000-0000-000000000001', 'UP261201002')");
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

	private String q(String sql, Object... args) {
		return jdbc.queryForObject(sql.replace("<S>", SCHEMA), String.class, args);
	}

	@Test
	@DisplayName("매물: 같은 사용자의 두 줄은 로그인 아이디로 옮겨지고, 짝 없는 uid 줄은 그대로")
	void listingKeysMoved() {
		List<String> users = jdbc.queryForList("select user_id from userkeytest.trd_prod_reg order by reg_date", String.class);
		assertThat(users).containsExactly("keyuser1", "keyuser1", "UP261201999");
	}

	@Test
	@DisplayName("거래·바구니·이력: 구매자와 판매자 칸이 모두 로그인 아이디")
	void tradeKeysMoved() {
		for (String table : new String[] { "trd_trade_info", "trd_cart_info", "trd_trade_history" }) {
			Map<String, Object> row = jdbc.queryForMap("select user_id, seller_id from userkeytest." + table);
			assertThat(row).as(table).containsEntry("user_id", "keyuser2").containsEntry("seller_id", "keyuser1");
		}
	}

	@Test
	@DisplayName("문의 작성자 칸은 author_user_id 로 이름이 바뀌고 값이 로그인 아이디, 옛 칸은 없다")
	void inquiryAuthorMoved() {
		assertThat(q("select author_user_id from <S>.trd_inquiry")).isEqualTo("keyuser1");
		assertThat(q("select author_user_id from <S>.trd_inquiry_reply")).isEqualTo("keyuser2");
		assertThat(jdbc.queryForList("select column_name from information_schema.columns where table_schema = ? and column_name = 'author_uid'",
				String.class, SCHEMA)).isEmpty();
	}

	@Test
	@DisplayName("사용자 테이블은 그대로 — uid 가 PK 로 남고 로그인 아이디 값도 같다")
	void userTableUntouched() {
		assertThat(jdbc.queryForList("select uid || ':' || user_id from userkeytest.trd_user_info order by uid", String.class))
			.containsExactly("UP261201001:keyuser1", "UP261201002:keyuser2");
	}

	@Test
	@DisplayName("사용자를 가리키는 칸은 모두 varchar(20)")
	void columnsAre20() {
		List<String> wrong = jdbc.queryForList("""
				select table_name || '.' || column_name from information_schema.columns
				 where table_schema = ? and character_maximum_length <> 20
				   and (table_name, column_name) in (('trd_prod_reg','user_id'), ('trd_trade_info','user_id'), ('trd_trade_info','seller_id'),
				        ('trd_cart_info','user_id'), ('trd_cart_info','seller_id'), ('trd_trade_history','user_id'),
				        ('trd_trade_history','seller_id'), ('trd_inquiry','author_user_id'), ('trd_inquiry_reply','author_user_id'))
				""", String.class, SCHEMA);
		assertThat(wrong).isEmpty();
	}

}
