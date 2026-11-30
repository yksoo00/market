# 상품상태 3종 + 제조년월·사용기간 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 상품상태를 `미개봉 / 단순 개봉 / 중고` 로 바꾸고, 매물에 제조년월·사용기간을 추가해 등록·표시·검색 필터에서 쓴다.

**Architecture:** `trd_prod_reg` 에 nullable 컬럼 2개를 `db/` PR 로 먼저 추가한다. 코드 PR 은 상태 값 교체(데이터 변환 마이그레이션 포함)와 새 칸 사용을 함께 담는다.

**Tech Stack:** Spring Boot 4.1, Flyway, PostgreSQL 16, Next.js 16, zod (새 의존성 없음)

## 설계

| 항목 | 결정 (사용자, 2026-11-30) |
|---|---|
| 상품상태 | `미개봉`(포장을 뜯지 않은 새 제품), `단순 개봉`(뜯었지만 사용하지 않음), `중고`(사용한 적 있음). 괄호 안은 화면 설명 문구. 좋은 순서도 이 순서 |
| 제조년월 | `prod_mufc_ym varchar(6)` yyyyMM, 선택. `198001` ~ 한국 날짜의 이번 달 |
| 사용기간 | `use_period integer` 개월, 0~600. `중고` 는 필수. 다른 상태는 NULL (값이 오면 400) |
| 상태를 중고가 아닌 값으로 수정 | 서버가 `use_period` 를 NULL 로 비운다 |
| 기존 데이터 | `신품` → `단순 개봉`, `신품대비 …` → `중고`. 대상: `trd_prod_reg`, `trd_trade_info`, `trd_cart_info` 의 `prod_state`. 그 밖의 옛 자유 글은 그대로. `%` 값은 복구 불가 |
| 사용기간이 빈 옛 중고 매물 | 조회는 그대로. 수정하려면 사용기간을 넣어야 저장 |
| 필터: 상태 | "이 상태 이상": `state=sealed`(미개봉), `state=opened`(단순 개봉 이상) |
| 필터: 제조년월 | `madeFrom=yyyyMM` 이후(같은 달 포함). 값 없는 매물 제외 |
| 필터: 사용기간 | `maxUse=N` 개월 이하. 미개봉·단순 개봉은 0개월로 보고 포함. 값 없는 중고는 제외 |
| 장바구니·거래 기록 | 새 두 값은 복사하지 않는다 (컬럼 추가 없음) |

## Global Constraints

- 화면 문구는 `frontend/src/messages/` 에만. 논리명은 "제조년월", "사용기간".
- 검증은 zod 와 Bean Validation·서비스 두 층. 수치는 `docs/security.md` "입력 검증" 에 먼저 적는다.
- 새 컬럼은 DB 코멘트와 `DevTableAliases` 별명을 같이 단다 (`DevTableAliasTest`).
- API 필드 이름: `mfgYm` (string `yyyyMM` | null), `usePeriod` (int | null). 수정 요청에서 `mfgYm: ""` 는 비우기.
- PR #178 머지 후 `dev` 에서 시작한다.

## Review Focus

- 중고 → 미개봉으로 수정: 사용기간이 남지 않고 NULL.
- 사용기간이 빈 옛 중고 매물에서 재고만 수정: 400, 사용기간 칸에 오류 표시.
- 이번 달 제조년월은 통과, 다음 달은 400. 월 `13`·`00` 은 400. 한국 날짜 기준(UTC 월말 저녁).
- 사용기간 `0` 인 중고는 저장되고 `maxUse` 필터에 포함.
- 옛 다량 등록 양식(두 열 없음)은 읽히고, 옛 상태 글(`신품`)은 "확인 필요" 줄이 된다.

---

### Task 1: DB 컬럼 추가 (`db/listing-mfg-use-period` 브랜치, 별도 PR)

**Files:** Create `backend/src/main/resources/db/migration/V202611301100__listing_mfg_ym_use_period.sql` · Modify `listing/domain/Listing.java` 는 건드리지 않음 · Modify `devtools/DevTableAliases.java`, `docs/data-model.md` · Test `SchemaConstraintsTest.java`

**Produces:** `trd_prod_reg.prod_mufc_ym varchar(6) null`, `trd_prod_reg.use_period integer null`

- [ ] `SchemaConstraintsTest` 에 추가: `column("trd_prod_reg","prod_mufc_ym")` = `"character varying(6) YES"`, `column("trd_prod_reg","use_period")` = `"integer YES"`
- [ ] `./gradlew test --tests "*SchemaConstraintsTest"` → FAIL
- [ ] 마이그레이션 작성: `add column` 2개 + 코멘트 `'제조년월'`, `'사용기간'`. 상단에 되돌리기(`drop column` 2개). 별명·문서 갱신
- [ ] `./gradlew test --tests "*SchemaConstraintsTest" --tests "*DevTableAliasTest"` → PASS
- [ ] `./gradlew check` → PASS, 커밋 `db: 매물에 제조년월·사용기간 컬럼 추가`, PR. 머지를 기다린다

### Task 2: 상품상태 3종으로 교체 (`feat/prod-state-three` 브랜치)

**Files:**
- Create: `db/migration/V202611301200__prod_state_three_values.sql` (데이터 변환만)
- Modify (backend): `listing/service/ProdStates.java`, `listing/dto/ListingCreateRequest.java`, `listing/dto/ListingSearchCondition.java`, `listing/repository/ListingSearchRepository.java`, `listing/service/ListingBulkTemplate.java` (`ListingUpdateRequest` 는 상수 참조라 확인만), `trade/service/CartBulkConditions.java`, `trade/service/CartBulkTemplate.java`
- Modify (frontend): `lib/validation/listing.ts`, `lib/listingEdit.ts`, `lib/search.ts`, `messages/listing.ts`, `messages/search.ts`, 검색 상태 필터 UI
- Modify: `docs/security.md`, `docs/decisions.md`, `docs/data-model.md`, `docs/demo/build-demo-data.mjs`·`assets/listings.json` (생성된 xlsx 는 스크립트로 다시 만든다)

**Produces:** `ProdStates.LABELS = List.of("미개봉","단순 개봉","중고")`, `ProdStates.USED = "중고"` · TS `PROD_STATES = ["미개봉","단순 개봉","중고"] as const` · `StateFilter = "sealed" | "opened"`

- [ ] 테스트 먼저
  - `ProdStatesTest`: `rank("미개봉")==0`, `rank("단순 개봉")==1`, `rank("중고")==2`, `rank("신품")==-1`
  - `ListingApiTest`: 세 값 201, `신품`·`신품대비 80~89%` 400
  - `ListingSearchApiTest`: `state=sealed` 는 미개봉만, `state=opened` 는 미개봉+단순 개봉, `state=new` 400. `sort=stateAsc/Desc` 는 위 순서
  - 마이그레이션 테스트(`CartInfoMigrationTest` 의 별도 스키마 방식): `신품`→`단순 개봉`, `신품대비 70%`·`신품대비 50% 미만`→`중고`, `양호` 그대로, 세 테이블 모두
  - `lib/listingEdit.test.ts`: `prodStateFromStored("신품")` = `"단순 개봉"`, `"신품대비 80~89%"` = `"중고"`, `"양호"` = `""`
- [ ] 해당 테스트 실행 → FAIL
- [ ] 구현. 서버 패턴 `^(미개봉|단순 개봉|중고)$`, 문구 `"상품상태는 목록에서 고른 값이어야 합니다 (미개봉, 단순 개봉, 중고)."`. 드롭다운 문구에 설명을 붙인다(저장 값은 세 이름 그대로)
- [ ] 기존 테스트·E2E 의 `"신품"` 값을 새 값으로 바꾼다
- [ ] 해당 테스트 + `pnpm typecheck && pnpm lint && pnpm test` → PASS, 커밋 `feat: 상품상태를 미개봉·단순 개봉·중고로`

### Task 3: 제조년월·사용기간 저장과 표시 (같은 브랜치)

**Files:** `listing/domain/Listing.java`, `listing/dto/{ListingCreateRequest,ListingUpdateRequest,ListingResponse}.java`, `listing/service/ListingService.java` · 프론트 `lib/validation/{listing,listingEdit}.ts`, `lib/{listingForm,listingEdit,listingDetail,compare}.ts`, `components/listing/{ListingForm,ListingEditForm,ProdStateField}.tsx`, `types/listing.ts`, `messages/listing.ts`, 검색 목록 `components/search/ResultList.tsx` · `bruno/listings/`

**Consumes:** `ProdStates.USED`
**Produces:** `Listing.getMfgYm(): String`, `Listing.getUsePeriod(): Integer` (컬럼 `prod_mufc_ym`, `use_period`) · 오류 필드 이름 `mfgYm`, `usePeriod`

- [ ] 테스트 먼저 (`ListingApiTest`): 중고+`usePeriod` 없음 400 `fields.usePeriod` · 미개봉+`usePeriod=1` 400 · `usePeriod` 0·600 통과, -1·601 400 · `mfgYm` 이번 달 통과, 다음 달·`202413`·`197912` 400 · 중고→미개봉 수정 뒤 응답 `usePeriod` null · 사용기간 빈 중고의 재고만 수정 400 · `mfgYm:""` 수정은 비우기
- [ ] 프론트 `lib/validation/listing.test.ts`·`listingEdit.test.ts` 에 같은 경계값 추가
- [ ] 실행 → FAIL
- [ ] 구현. 오류 문구: `"중고는 사용기간을 입력해 주세요."`, `"사용기간은 중고일 때만 입력합니다."`, `"사용기간은 0~600개월입니다."`, `"제조년월은 이번 달까지의 연월이어야 합니다."`. 폼은 중고일 때만 사용기간 칸을 보인다. 입력은 `<input type="month">`, 요청 값은 `yyyyMM`. 상세 행 "제조년월"(`YYYY-MM`), "사용기간"(`N개월`), 값 없으면 `–`. 목록 상태 칸은 중고면 `중고 · 14개월`
- [ ] PASS, 커밋 `feat: 매물 제조년월·사용기간`

### Task 4: 검색 필터

**Files:** `listing/dto/ListingSearchCondition.java`, `listing/repository/ListingSearchRepository.java` · `lib/search.ts`, `lib/validation/searchFilter.ts`, 상세 필터 UI, `messages/search.ts`, `bruno/listings/list.bru`

**Produces:** 쿼리 `madeFrom`(`^\d{4}(0[1-9]|1[0-2])$`), `maxUse`(0~600)

- [ ] 테스트 먼저: `madeFrom=202403` 은 202403·202501 포함, 202402·값 없음 제외 · `maxUse=12` 는 미개봉·단순 개봉·중고 12 포함, 중고 13·값 없는 중고 제외 · 잘못된 형식 400 · `lib/search.test.ts` 에 URL 왕복
- [ ] FAIL → 구현 (값은 파라미터 바인딩) → PASS, 커밋 `feat: 제조년월·사용기간 검색 필터`

### Task 5: 다량 등록 엑셀

**Files:** `listing/service/{ListingBulkParser,ListingBulkTemplate,ListingBulkService}.java`, `listing/dto/BulkRowDto.java` · `lib/bulkListing.ts`, `lib/bulkStorage.ts`, `lib/validation/bulkListing.ts`, `components/listing/BulkRows.tsx`, `types/listing.ts`

**Consumes:** Task 3 의 검증 규칙·문구

- [ ] 테스트 먼저: 열 `제조년월`·`사용기간`(필수 헤더 아님) 읽기 · `2024-03`·`202403` 모두 `202403` · 두 열 없는 옛 양식 읽힘 · 중고인데 사용기간 빈 줄은 `fields.usePeriod`
- [ ] FAIL → 구현 → PASS
- [ ] `./gradlew check`, 프론트 3종, 관련 E2E(`flow`, `bulk-listing`, `bulk-listing-template`) 1번 → PASS, PR. `/code-review`, 마이그레이션이 있어 `/security-review`
