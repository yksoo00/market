# 기초코드 테이블 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: superpowers:executing-plans. Steps use checkbox (`- [ ]`) syntax.

**Goal:** `trd_basic_code` 테이블을 만들고 코드 31줄을 넣는다.

**Architecture:** Flyway 마이그레이션 두 개만 추가한다. 애플리케이션 코드(엔티티·API·화면)는 바꾸지 않는다.

**Tech Stack:** Flyway, PostgreSQL 16, JUnit + Testcontainers(`JdbcTemplate`)

**Spec:** `docs/superpowers/specs/2026-12-01-basic-code-design.md` (컬럼·31줄 값의 원본은 `docs/data-model.md` "기초코드" 절)

## Global Constraints

- 정의서와 다른 점은 `code_type_eng` varchar(50) 하나.
- PK `trd_basic_code_pkey (code_class_eng, code_type_eng, code_id)`. 다른 인덱스·제약·기본값·외래키 없음.
- `is_usage`='Y', `dt_reg`=실행 시각 UTC `yyyyMMddHHmmss`, `spare_col`=null.
- 기존 컬럼 값은 바꾸지 않는다.
- `db/basic-code` 브랜치. 작업 폴더의 다른 미커밋 파일(`UserMenu.tsx`, `MyProfile.tsx`, `messages/my.ts`, `TrustTemperature.tsx`, `2026-11-30-free-share-design.md`)은 커밋하지 않는다.

## Review Focus

없음. 사용자 입력과 애플리케이션 동작이 없고, 테이블 모양과 데이터는 아래 테스트가 고정한다.

---

### Task 1: 테이블과 데이터

**Files:**
- Create: `backend/src/main/resources/db/migration/V202612011000__create_basic_code.sql`
- Create: `backend/src/main/resources/db/migration/V202612011010__seed_basic_code.sql`
- Create: `backend/src/test/java/com/company/market/BasicCodeMigrationTest.java`
- Modify: `docs/data-model.md` ("기초코드" 절의 "아직 구현 전" 문장)

**Interfaces:** 다음 작업 없음.

- [ ] **Step 1: 브랜치**

`git switch -c db/basic-code` (현재 `dev`. 먼저 `git fetch` 로 `origin/dev` 와 같은지 확인하고, 다르면 멈추고 알린다.)

- [ ] **Step 2: 실패하는 테스트** — `InquiryMigrationTest` 와 같은 설정(`@Import(TestInfraConfiguration.class) @SpringBootTest @ActiveProfiles("test")`, `JdbcTemplate`).

```java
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
			+ "and code_type_kor is not null", Integer.class)).isEqualTo(31);
}
```

- [ ] **Step 3: 실패 확인** — `backend/` 에서 `./gradlew test --tests "*BasicCodeMigrationTest"` (Docker 필요). 기대: FAIL (테이블 없음).

- [ ] **Step 4: 마이그레이션 두 개 작성**
  - 생성: 컬럼은 `docs/data-model.md` 표 그대로, `comment on column` 에 논리명(기존 `V202611051100` 방식). 파일 주석에 정의서와 다른 점, `-- 되돌리기: drop table trd_basic_code;`
  - 데이터: `insert` 31줄. 영어·한글 종류 이름과 `code_class_kor` 는 `docs/data-model.md` 표 값. `TRADE_STATS` 의 `code_type_kor` 는 `code_name` 과 같다. `dt_reg` 는 `to_char(now() at time zone 'UTC', 'YYYYMMDDHH24MISS')`. 파일 주석에 `-- 되돌리기: delete from trd_basic_code;`

- [ ] **Step 5: 통과 확인** — Step 3 명령. 기대: PASS (2 tests).

- [ ] **Step 6: 문서** — "아직 구현 전 …" 문장을 `구현: V202612011000·V202612011010. 지금 서비스는 이 테이블을 읽지 않고, 기존 컬럼은 글자 값을 저장한다 (사용자 결정 2026-12-01).` 로 바꾼다. 표의 "지금 저장하는 값" 열은 유지. "`trd_prod_reg` 값은 적용 계획 때 확인" 문구는 지운다.

- [ ] **Step 7: 전체 검사** — `backend/` 에서 `./gradlew check`. 기대: BUILD SUCCESSFUL.

- [ ] **Step 8: 커밋** — 위 4개 파일 + 설계·계획 문서만 `git add` (파일 경로 지정). 메시지 `db: 기초코드 테이블 추가`. `git status` 로 다른 미커밋 파일이 빠졌는지 확인.

- [ ] **Step 9: 푸시와 PR** — 대상 `dev`. 이후 `/code-review` 1회 (CLAUDE.md). 마이그레이션이 있으므로 `/security-review` 도 실행. 머지는 사용자.
