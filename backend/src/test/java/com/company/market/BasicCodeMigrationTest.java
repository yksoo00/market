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
	@DisplayName("코드 31줄이 구분·종류·코드·이름까지 정해진 값이다")
	void seedRows() {
		assertThat(jdbc.queryForList("select code_class_eng || '|' || code_class_kor || '|' || code_type_eng || '|' || code_type_kor "
				+ "|| '|' || code_id || '|' || code_name from trd_basic_code", String.class))
			.containsExactlyInAnyOrder(
					"CATEGORY_DEPTH|카테고리구분|Personal Use|개인용|P|개인용",
					"CATEGORY_DEPTH|카테고리구분|Corporate Use|기업용|E|기업용",
					"CATEGORY_DEPTH|카테고리구분|General Use|일반용|G|일반용",
					"CATEGORY_CLASS|분류레벨|Major|대분류|1|대",
					"CATEGORY_CLASS|분류레벨|Middle|중분류|2|중",
					"CATEGORY_CLASS|분류레벨|Minor|소분류|3|소",
					"USER_CLASS|사용자구분|Personal User|개인사용자|P|개인회원",
					"USER_CLASS|사용자구분|Corporate User|기업사용자|E|기업회원",
					"COMPANY_TYPE|기업구분|Corporation|법인사업자|1|법인사업자",
					"COMPANY_TYPE|기업구분|Sole Proprietor|개인사업자|2|개인사업자",
					"CONTACT_METHOD|연락수단|All|전체|1|전체",
					"CONTACT_METHOD|연락수단|Phone|휴대폰|2|휴대폰",
					"CONTACT_METHOD|연락수단|Email|이메일|3|이메일",
					"PROD_STATE|상품상태|Unopened|미개봉|100|미개봉",
					"PROD_STATE|상품상태|Opened Unused|단순 개봉|95|단순 개봉",
					"PROD_STATE|상품상태|Used|중고|90|중고",
					"WARRANTY_COVERAGE|불량지원방법|Replacement|대체|1|대체",
					"WARRANTY_COVERAGE|불량지원방법|Refund|환불|2|환불",
					"TRADE_TYPE|거래종류|Product Registration|등록|1|등록",
					"TRADE_TYPE|거래종류|Purchase Review|구매검토|2|구매검토",
					"TRADE_TYPE|거래종류|Quote Adjustment|견적조정|3|견적조정",
					"TRADE_TYPE|거래종류|Trade|거래|4|거래",
					"TRADE_STATS|거래상태|Comparison Cart|비교용|1|비교용",
					"TRADE_STATS|거래상태|Shopping Cart|장바구니|2|장바구니",
					"TRADE_STATS|거래상태|Quote Requested|견적요청|3|견적요청",
					"TRADE_STATS|거래상태|Quote Accepted|견적수락|4|견적수락",
					"TRADE_STATS|거래상태|Quote Rejected|견적거절|5|견적거절",
					"TRADE_STATS|거래상태|Purchase Requested|구매요청|6|구매요청",
					"TRADE_STATS|거래상태|Purchase Confirmed|구매확정|7|구매확정",
					"CART_TYPE|바구니구분|Comparison Cart|비교용|1|비교용",
					"CART_TYPE|바구니구분|Shopping Cart|장바구니|2|장바구니");
		assertThat(jdbc.queryForObject("select count(*) from trd_basic_code where is_usage = 'Y' "
				+ "and dt_reg ~ '^[0-9]{14}$' and spare_col is null", Integer.class)).isEqualTo(31);
	}

	@Test
	@DisplayName("테이블·컬럼 설명(한글)이 정의서 논리명이다")
	void commentsAreLogicalNames() {
		assertThat(jdbc.queryForObject("select obj_description('trd_basic_code'::regclass, 'pg_class')", String.class)).isEqualTo("기초 마스터");
		assertThat(jdbc.queryForList("select col_description('trd_basic_code'::regclass, ordinal_position) from information_schema.columns "
				+ "where table_schema = current_schema() and table_name = 'trd_basic_code' order by ordinal_position", String.class))
			.containsExactly("구분_영어", "구분_한글", "종류_영어", "종류_한글", "코드", "코드 명", "사용여부", "등록 일시", "예비컬럼");
	}

}
