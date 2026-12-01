package com.company.market;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

/** 기초코드 테이블(V202612011000)과 코드 값(V202612011010) — 스펙 2026-12-01-basic-code-design.md */
@Import(TestInfraConfiguration.class)
@SpringBootTest
@ActiveProfiles("test")
class BasicCodeMigrationTest {

	@Autowired
	JdbcTemplate jdbc;

	@Test
	@DisplayName("컬럼 길이·NOT NULL·PK 가 설계대로다")
	void tableHasDefinedShape() {
		assertThat(jdbc.queryForList("select column_name || ' ' || character_maximum_length || ' ' || is_nullable "
				+ "from information_schema.columns where table_schema = current_schema() and table_name = 'trd_basic_code' "
				+ "order by ordinal_position", String.class))
			.containsExactly("code_class_eng 20 NO", "code_class_kor 20 YES", "code_type_eng 50 NO", "code_type_kor 20 YES",
					"code_id 10 NO", "code_name 50 NO", "is_usage 1 YES", "dt_reg 14 YES", "spare_col 40 YES");
		assertThat(jdbc.queryForObject("select indexdef from pg_indexes where schemaname = current_schema() "
				+ "and indexname = 'trd_basic_code_pkey'", String.class))
			.contains("(code_class_eng, code_type_eng, code_id)");
	}

	@Test
	@DisplayName("코드 24줄이 있다")
	void seedRows() {
		assertThat(jdbc.queryForList("select code_class_eng || ':' || code_id || '=' || code_name from trd_basic_code", String.class))
			.containsExactlyInAnyOrder(
					"USER_CLASS:P=개인회원", "USER_CLASS:E=기업회원",
					"COMPANY_TYPE:1=법인사업자", "COMPANY_TYPE:2=개인사업자",
					"CONTACT_METHOD:1=전체", "CONTACT_METHOD:2=휴대폰", "CONTACT_METHOD:3=이메일",
					"PROD_STATE:100=미개봉", "PROD_STATE:95=단순 개봉", "PROD_STATE:90=중고",
					"WARRANTY_COVERAGE:1=대체", "WARRANTY_COVERAGE:2=환불",
					"TRADE_TYPE:1=구매검토", "TRADE_TYPE:2=견적조정", "TRADE_TYPE:3=거래",
					"TRADE_STATS:1=비교용", "TRADE_STATS:2=장바구니", "TRADE_STATS:3=견적요청", "TRADE_STATS:4=견적수락",
					"TRADE_STATS:5=견적거절", "TRADE_STATS:6=구매요청", "TRADE_STATS:7=구매확정",
					"CART_TYPE:1=비교용", "CART_TYPE:2=장바구니");
		assertThat(jdbc.queryForObject("select count(*) from trd_basic_code where is_usage = 'Y' "
				+ "and dt_reg ~ '^[0-9]{14}$' and spare_col is null and code_class_kor is not null "
				+ "and code_type_kor is not null", Integer.class)).isEqualTo(24);
	}

}
