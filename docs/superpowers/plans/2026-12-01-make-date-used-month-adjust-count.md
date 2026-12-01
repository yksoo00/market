# 제조년월일·사용월수·조정회수 구현 계획

> **For agentic workers:** REQUIRED SUB-SKILL: superpowers:executing-plans (직접 구현). 단계는 체크박스(`- [ ]`)로 추적.

**Goal:** 매물의 제조년월·사용기간 컬럼을 정의서대로 `make_date`·`used_month` 로 바꾸고, 제조일은 일까지 받으며, 거래정보에 `adjust_count` 컬럼을 추가한다.

**Architecture:** 새 Flyway 마이그레이션 1개로 이름·길이·기존 값을 바꾼다. 제조일은 API 필드까지 `makeDate`(yyyyMMdd)로 바꾼다. 사용월수는 컬럼 매핑만 바꾼다.

**Tech Stack:** Spring Boot, Flyway, PostgreSQL 16, Next.js, zod.

## 설계

사용자 지시 2026-12-01 (정의서 캡처 2장).

| 테이블 | 지금 | 변경 |
|---|---|---|
| `trd_prod_reg` | `prod_mufc_ym varchar(6)` | `make_date varchar(10)`, 주석 `제조년월일` |
| `trd_prod_reg` | `use_period integer` | `used_month integer`, 주석 `사용월수` |
| `trd_trade_info` | 없음 | `adjust_count integer default 0` (**nullable**), 주석 `조정회수` |

- 제조년월일은 일까지 받는다. 저장·API 값은 `yyyyMMdd`.
- 기존 6자리 값은 뒤에 `01` 을 붙인다.
- 조정회수는 컬럼만 추가한다. 엔티티 매핑과 증가 로직은 없다.
- 두 옛 컬럼은 `main` 에 없다. 그래서 이름 변경을 배포 1회로 한다. `dev` 에 적용된 옛 마이그레이션 파일은 고치지 않는다.

내가 정한 것 (승인 때 확인):

- API·화면 필드 `mfgYm` 은 `makeDate` 로 바꾼다. 이름의 `Ym` 이 새 값과 어긋나기 때문이다.
- API 필드 `usePeriod` 와 화면 문구 "사용기간(개월)"은 그대로 둔다. 뜻과 값이 안 바뀐다.
- 검색 필터는 지금처럼 **연월**로 고른다("2024-03 이후"). `madeFrom=yyyyMM` 과 비교식은 안 바꾼다. 문자열 비교라서 `"20240301" >= "202403"` 은 참, `"20240229" >= "202403"` 은 거짓이다. 라벨만 "제조년월일"로 바꾼다.
- 브랜치는 PR 하나다. `db/` 만 먼저 머지하면 앱이 옛 컬럼을 찾아 `dev` 가 깨진다.

## Global Constraints

- 시작 조건: PR #180 머지 후 `dev` 에서 `db/make-date-used-month` 를 만든다. #181 이 먼저 머지되면 그 `dev` 에서 만든다.
- 작업 트리의 미커밋 파일(`UserMenu.tsx`, `MyProfile.tsx`, `messages/my.ts`, `TrustTemperature.tsx`, `free-share-design.md`)은 커밋에 넣지 않는다.
- 제조년월일 범위: `19800101` ~ 한국 날짜의 오늘. 선택 입력. 실제로 있는 날짜만. 수정에서 `""` 는 비우기.
- 서버 오류 문구: `제조년월일은 오늘까지의 날짜여야 합니다.`
- 프론트 오류 문구: `제조년월일은 오늘까지의 날짜로 입력하세요 (예: 2024-03-15)`
- 문구는 `frontend/src/messages/` 에만 둔다.
- 테스트를 포함해 UTF-8(BOM 없음), 필요한 줄만 고친다.

## Review Focus

- 옛 엑셀 양식(헤더 `제조년월`): 칸을 **조용히 버리지 않는다**. 헤더가 선택 항목이라 이름만 바꾸면 값이 사라진다. 옛 헤더도 같은 칸으로 읽는다. (작업 2)
- 옛 양식의 6자리 값 `202403`: 일을 지어내지 않고 그 줄에 `makeDate` 오류를 낸다. (작업 2)
- 없는 날짜 `20230229`: 400. `20240229`: 통과. (작업 2)
- 한국 날짜의 오늘은 통과, 내일은 400. (작업 2)
- 제조일이 null 인 기존 행: 마이그레이션 뒤에도 null. `01` 만 들어가면 안 된다. (작업 1)

---

### 작업 1: 마이그레이션과 컬럼 매핑

**Files:**
- Create: `backend/src/main/resources/db/migration/V202612010900__make_date_used_month_adjust_count.sql`
- Create: `backend/src/test/java/com/company/market/MakeDateMigrationTest.java` (`DropMufcDateMigrationTest` 방식: 별도 스키마, 직전 버전까지 적용 후 데이터 입력, 나머지 적용)
- Modify: `listing/domain/Listing.java`, `devtools/DevTableAliases.java`, `listing/repository/ListingSearchRepository.java`
- Test: `SchemaConstraintsTest.java`, `ListingSearchApiTest.java`, `ListingApiTest.java` (SQL 의 컬럼 이름)
- Docs: `docs/data-model.md` (두 테이블)

**Produces:** `Listing.makeDate` (`@Column(name = "make_date")`), `Listing.usePeriod` (`@Column(name = "used_month")`)

- [ ] **1.** 실패하는 테스트를 쓴다.
  - 스키마: `make_date` = `character varying(10) YES`, `used_month` = `integer YES`, `trd_trade_info.adjust_count` = `integer YES`, 기본값 `0`. `prod_mufc_ym`·`use_period` 는 없다.
  - 데이터: `'202403'` 행은 `'20240301'`, null 행은 null, `use_period=12` 행은 `used_month=12`, 기존 거래 행은 `adjust_count=0`.
- [ ] **2.** `./gradlew test --tests "*SchemaConstraintsTest" --tests "*MakeDateMigrationTest"` 실행. FAIL 확인.
- [ ] **3.** 마이그레이션을 쓴다. 파일 머리에 이유, 호환성(`main` 에 옛 컬럼 없음), 되돌리기를 적는다.

```sql
alter table trd_prod_reg rename column prod_mufc_ym to make_date;
alter table trd_prod_reg alter column make_date type varchar(10);
update trd_prod_reg set make_date = make_date || '01' where length(make_date) = 6;
alter table trd_prod_reg rename column use_period to used_month;
alter table trd_trade_info add column adjust_count integer default 0;

comment on column trd_prod_reg.make_date is '제조년월일';
comment on column trd_prod_reg.used_month is '사용월수';
comment on column trd_trade_info.adjust_count is '조정회수';
```

- [ ] **4.** 매핑을 바꾼다. 자바 필드 `mfgYm` 은 `makeDate` 로 바꾸고, 검색 JPQL 도 `l.makeDate` 로 바꾼다. 개발용 별칭은 `make_date`=제조년월일, `used_month`=사용월수, `adjust_count`=조정회수.
- [ ] **5.** `./gradlew test --tests "*SchemaConstraintsTest" --tests "*MakeDateMigrationTest" --tests "*ListingSearchApiTest"` 실행. PASS 확인.
- [ ] **6.** 작업 2와 함께 컴파일되는 상태에서 커밋: `db: 제조년월일·사용월수 컬럼 이름 변경, 거래 조정회수 추가`

### 작업 2: 백엔드 — 제조년월일 `yyyyMMdd`

**Files:**
- Modify: `listing/service/UsageRules.java`, `ListingService.java`, `ListingBulkService.java`, `ListingBulkParser.java`
- Modify: `listing/dto/` 의 `ListingCreateRequest`, `ListingUpdateRequest`, `ListingResponse`, `BulkRowDto`
- Modify: 다량 등록 양식에서 `제조년월` 헤더·예시를 만드는 곳
- Test: `ListingApiTest.java`, `ListingBulkParserTest.java`, 다량 등록 테스트
- Docs: `bruno/listings/*.bru`, `docs/security.md` "입력 검증" 표

**Produces:** JSON 필드 `makeDate` (`@Size(max = 8)`), `static void UsageRules.checkMakeDate(String makeDate, LocalDate today, Map<String, String> failures)`

- [ ] **1.** 테스트를 먼저 바꾼다.
  - `makeDateRules`: 400 = `202403`, `19791231`, 내일, `20230229`, `20241301`, `2024-03-15`. 통과 = `19800101`, `20240229`, 오늘. `""` 는 비우기. 오류는 `fields.makeDate`.
  - 파서: 날짜 셀 2024-03-15 는 `20240315`. 헤더 `제조년월` 과 `제조년월일` 둘 다 `makeDate` 로 읽는다.
  - 다량 등록: `2024-03-15`·`2024.03.15`·`20240315` 는 `20240315`. `202403` 은 그 줄의 `makeDate` 오류.
- [ ] **2.** `./gradlew test --tests "*ListingApiTest" --tests "*ListingBulk*"` 실행. FAIL 확인.
- [ ] **3.** 구현한다.
  - 검증: 8자리 확인 뒤 `LocalDate.parse(value, DateTimeFormatter.BASIC_ISO_DATE)`.
  - 다량 등록 정규화: `yearMonth` 를 대체한다. `\d{4}[-./]\d{2}[-./]\d{2}` 에서만 구분 문자를 뺀다.
  - 파서의 날짜 셀 특례(연월만 남기기)는 연월일을 남기게 바꾼다.
  - 양식 헤더는 `제조년월일`, 읽을 때 `제조년월` 도 받는다.
- [ ] **4.** 같은 명령 실행. PASS 확인.
- [ ] **5.** 커밋: `feat(backend): 제조년월일을 일까지 받는다`

### 작업 3: 프론트

**Files:**
- Modify: `components/listing/UsageFields.tsx`, `BulkRows.tsx`, `ListingEditForm.tsx`, `ListingForm.tsx`
- Modify: `lib/` 의 `listingForm.ts`, `listingEdit.ts`, `listingDetail.ts`, `bulkListing.ts`, `bulkStorage.ts`, `validation/{listing,listingEdit,bulkListing}.ts`
- Modify: `types/listing.ts`, `types/listingBulk.ts`, `messages/listing.ts`, `messages/search.ts`
- Test: 위 `lib` 의 `*.test.ts`

**Consumes:** 작업 2의 `makeDate` (`yyyyMMdd`)

- [ ] **1.** 테스트를 먼저 바꾼다.
  - 등록·수정 검증: 통과 = `""`, `1980-01-01`, 오늘, `2024-02-29`. 실패 = `1979-12-31`, 내일, `2023-02-29`, `2024-03`.
  - 전송: `2024-03-15` 는 `20240315`.
  - 수정 초기값·상세 표시: `20240315` 는 `2024-03-15`.
  - 다량 검증: `20240315`·`2024.03.15` 통과, `202403` 실패.
- [ ] **2.** `pnpm test` 실행. FAIL 확인.
- [ ] **3.** 구현한다. 입력칸은 `type="date"`, `min="1980-01-01"`, `max={today}`. 실제 날짜 검사는 기존 `isValidDate` 를 쓴다. 라벨·오류 문구는 "제조년월일". 검색 필터의 입력 방식은 안 바꾸고 라벨만 바꾼다.
- [ ] **4.** `pnpm typecheck && pnpm lint && pnpm test` 실행. PASS 확인.
- [ ] **5.** 커밋: `feat(frontend): 제조년월일 입력을 날짜로`

### 작업 4: 결정 기록과 PR

- [ ] **1.** `docs/decisions.md` 아래에 2026-12-01 항목을 덧붙인다(이름 변경, 일까지, `01` 채움, 조정회수는 컬럼만). 맨 위 색인에 해당 줄이 있으면 맞춘다.
- [ ] **2.** `grep -rniE "mfgYm|prod_mufc_ym" backend/src/main/java frontend/src` 결과가 없는지 확인한다.
- [ ] **3.** `./gradlew check` 와 `pnpm typecheck && pnpm lint && pnpm test` 를 실행한다. 매물 등록 E2E spec 을 1번 실행한다.
- [ ] **4.** 커밋, 푸시, `dev` 대상 PR 생성. `/code-review` 1번, `/security-review` (마이그레이션 포함). 머지는 사용자가 한다.
