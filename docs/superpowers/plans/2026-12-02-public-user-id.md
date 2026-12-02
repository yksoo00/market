# 주소·응답의 판매자 키를 공개용 식별자(uid)로 — 구현 계획

> **For agentic workers:** REQUIRED SUB-SKILL: superpowers:executing-plans (직접 구현). 단계는 체크박스(`- [ ]`)로 추적.

**Goal:** 매물 주소와 API 요청·응답에 판매자의 로그인 아이디가 나가지 않게 하고, 그 자리에 공개용 식별자 `uid` 를 쓴다. DB 키와 서버 안의 사용자 키는 로그인 아이디 그대로다.

**Architecture:** 경계(컨트롤러·서비스가 입력을 받고 응답을 만드는 자리)에서만 `uid` ↔ 로그인 아이디를 바꾼다. 새 컴포넌트 `UserPublicIds` 가 한 곳에서 바꾸고, 목록은 페이지 단위로 한 번에 읽는다. DB·인증·세션은 안 바뀐다.

**Tech Stack:** Spring Boot, JPA, Next.js, Vitest, JUnit(Testcontainers).

## 설계

사용자 결정 2026-12-02: 개발자 도구와 주소로 보이는 판매자 로그인 아이디를 가린다(API 응답 점검 결과, 비로그인 공개 `GET /listings`·상세 응답과 주소가 가장 크다). `trd_user_info.uid`(`UP`+날짜+번호, varchar 11)가 이미 있어 새 컬럼이 없다.

### 바꾸는 곳 (점검으로 찾은 전부)

| 방향 | 위치 | 바꿈 |
|---|---|---|
| 응답 | `ListingResponse.userId` (`ListingService.toResponse`) | 로그인 아이디 → uid |
| 응답 | `ListingSearchItemResponse.userId` (`ListingService.toSearchItem`, 검색·장바구니·내 구매 매물 목록) | 〃 |
| 응답 | `ListingMineItemResponse.userId` (`ListingService.mine`) | 〃 (프론트가 주소를 이 값으로 만든다) |
| 응답 | `TradeResponse.sellerId` (`TradeService.toResponse`, 요청·목록·견적) | 〃 |
| 응답 | `CartBulkRowResult.ListingOption.sellerId` (다량구매 확인 결과) | 〃 |
| 응답 | 검색 커서 `regDate_userId` (`ListingService.encodeCursor`) | 커서에 uid |
| 요청 | `TradeCreateRequest.sellerId`, `QuoteCreateRequest.Item.sellerId`, `CartAddRequest.Item.sellerId`, `CompareRequest.Item.sellerId`, `CartBulkRowDto.sellerId` | uid 로 받아 서비스 안에서 로그인 아이디로 |
| 요청 | `ListingController` 경로 `{userId}` (`get`·`update`·`delete`) | 〃 |

바꾸지 않는 곳: 본인에게만 나가는 `/users/me` `id`·로그인 응답 `userId`(본인 값), 거래·이력의 상대 표시(이미 별명), `ListingTradeSnapshot.sellerId`(서버 안), 메일 수신자·링크.

### 규칙

- 공개 식별자 형식은 `^[A-Z]{2}\d{9}$`(uid). 이 모양이 아니거나 DB 에 없으면 **404 와 같은 응답**이다 — 로그인 아이디를 넣어 봐도 존재 여부를 알 수 없다. 로그인 아이디로 주소에 접근하면 404.
- 응답 필드 이름(`userId`·`sellerId`)은 그대로 두고 값만 uid 다(프론트는 불투명한 값으로 다룬다).
- 사용자 행이 없는(짝 없는) 판매자의 매물은 `uid` 가 없어 응답의 그 칸이 null 이다(정상 데이터에는 없다).

### 영향 검토

- 인증·DB·마이그레이션 없음. 응답 값만 바뀌고 요청은 uid 만 받는다(로그인 아이디로 오면 404/400).
- 목록 성능: 페이지의 판매자 로그인 아이디를 모아 `findAllByLoginIdIn` 한 번으로 uid 를 읽는다. 요청 쪽은 건당 `findById` 1번.
- `docs/security.md`(공개 식별자 규칙)·`decisions.md` 갱신. 이번 PR 의 로그인 아이디 노출 문구를 "주소·응답에는 uid, 로그인 아이디는 나가지 않는다"로 고친다.

### 범위 밖 (같이 점검했지만 따로)

에러 메시지·응답 헤더(캐시·CSP·HSTS)·운영 빌드 소스맵·콘솔 로그 점검, 로그인 외 rate limit(보류 중), 아이디 중복 확인 API 의 열거 가능성.

## Global Constraints

- 로그인 아이디가 공개 응답·주소·커서에 나가지 않는다. 서버 안(DB·JWT·Redis·소유자 비교)은 로그인 아이디.
- 새 라이브러리·컬럼·마이그레이션 없음. 캐시를 두지 않는다.
- 사용자 입력은 서버가 형식·존재를 검사한다(프론트는 안내용).
- 한글 파일은 필요한 줄만 국소 수정(BOM 없는 UTF-8). 바꾼 영역 테스트 먼저, 끝에 `./gradlew check` 1번.

## Review Focus

- 비로그인 `GET /listings`·`/listings/{uid}/{reg}` 응답과 `nextCursor` 에 로그인 아이디가 없다. → 작업 2
- 로그인 아이디를 경로·요청의 판매자 값에 넣으면 404/400 이고, 없는 uid 와 구분되지 않는다. → 작업 3
- 검색 다음 페이지 커서가 uid 로 이어진다(같은 초의 다른 판매자를 건너뛰지 않는다). → 작업 2
- 소유자 검사(수정·삭제·내 매물 구매 금지)가 uid → 로그인 아이디 변환 뒤에도 맞다. → 작업 3
- 다량구매 확인 → 담기 왕복이 uid 로 된다. → 작업 3

---

### 작업 1: 공개 식별자 변환기

**Files:**
- Create: `backend/src/main/java/com/company/market/user/service/UserPublicIds.java`
- Modify: `backend/src/main/java/com/company/market/user/repository/UserRepository.java`(필요하면 uid 조회)
- Test: `backend/src/test/java/com/company/market/user/service/UserPublicIdsTest.java`(신규, Spring 통합 `@Transactional`)

**Interfaces:**
- Produces: `@Service class UserPublicIds` —
  - `String publicIdOf(String loginId)`: 사용자의 uid, 없으면 null.
  - `Map<String, String> publicIdsOf(Collection<String> loginIds)`: 로그인 아이디 → uid(한 번 조회, 없는 건 빠짐).
  - `Optional<String> loginIdOf(String publicId)`: 형식(`^[A-Z]{2}\d{9}$`)이 아니거나 없으면 empty.

- [ ] **Step 1: 실패하는 테스트를 쓴다.** 사용자 2명을 저장: `publicIdOf` 가 각자의 uid, 없는 아이디는 null. `publicIdsOf` 가 두 건을 한 번에. `loginIdOf(uid)` 가 로그인 아이디, `loginIdOf("keyuser1")`(로그인 아이디)·`loginIdOf("UP000000000")`(없는 uid)·`loginIdOf("")`·`loginIdOf(null)` 은 empty.
- [ ] **Step 2:** `./gradlew test --tests "*UserPublicIdsTest"` 실행. FAIL 확인.
- [ ] **Step 3:** 구현한다. 형식 검사 뒤 `users.findById(publicId)`(PK = uid) → `getLoginId()`.
- [ ] **Step 4:** 같은 명령 PASS 확인.
- [ ] **Step 5:** 커밋 `feat(backend): 공개용 사용자 식별자 변환기`

### 작업 2: 응답을 uid 로

**Files:**
- Modify: `listing/service/ListingService.java`(`toResponse`·`toSearchItem`·`mine`·커서 인코딩·디코딩, 검색 메서드들), `trade/service/TradeService.java`(`toResponse`·목록·견적 응답 경로), `trade/service/CartBulkService.java`(`ListingOption.sellerId`), 필요하면 `CartService`(장바구니 목록의 매물 항목)
- Test: `ListingApiTest`·`ListingSearchApiTest`·`ListingMineApiTest`·`TradeApiTest`·`CartApiTest`·`CartBulkApiTest`·`TradeActivityApiTest` 의 해당 단언

**Interfaces:**
- Consumes: `UserPublicIds.publicIdOf`·`publicIdsOf`.
- 검색 커서: `regDate_uid`. `decodeCursor` 는 uid 를 로그인 아이디로 되돌려 쿼리에 쓴다(못 바꾸면 첫 페이지).

- [ ] **Step 1: 실패하는 테스트를 쓴다.**
  - 비로그인 `GET /api/v1/listings` 응답의 모든 `items[].userId` 가 `^UP\d{9}$` 이고 판매자 로그인 아이디와 다르다. 응답 본문 문자열 전체에 판매자 로그인 아이디가 없다(`nextCursor` 포함).
  - 상세 `GET /listings/{uid}/{reg}` 의 `userId` 가 uid. 내 매물 `GET /listings/mine` 의 `userId` 가 uid.
  - 거래 요청·목록 응답의 `sellerId` 가 uid, 로그인 아이디가 아니다. 다량구매 확인 결과 옵션의 `sellerId` 가 uid.
  - 21건 이상 검색 → `nextCursor` 로 다음 페이지가 이어지고(같은 초의 다른 판매자도 건너뛰지 않음) 커서에 로그인 아이디가 없다.
- [ ] **Step 2:** 바꾼 테스트만 실행(`--tests "*ListingApiTest" --tests "*ListingSearchApiTest" …`). FAIL 확인.
- [ ] **Step 3:** 구현한다. 목록은 페이지의 판매자 로그인 아이디를 모아 `publicIdsOf` 로 한 번에 바꾼다. `toSearchItem`·`toResponse` 는 uid 를 인자로 받게 한다.
- [ ] **Step 4:** 같은 테스트 PASS 확인. 이 작업의 테스트는 요청 쪽이 아직 로그인 아이디를 보내므로 요청 쪽 단언과 섞이지 않게 응답만 본다.
- [ ] **Step 5:** 커밋 `feat(backend): 매물·거래 응답의 판매자 키를 공개용 uid 로`

### 작업 3: 요청을 uid 로

**Files:**
- Modify: `listing/controller/ListingController.java`(경로 `{userId}` 해석), `listing/service/ListingService.java`(`get`·`update`·`delete` 의 소유자 키), `trade/service/TradeService.java`(`request`·`requestQuotes`), `trade/service/CartService.java`(`add`), `trade/service/CompareService.java`, `trade/service/CartBulkService.java`(`checkOne` 의 `row.sellerId()`)
- Test: 위 컨트롤러 API 테스트들의 요청 값(경로·본문의 판매자 키)을 uid 로, 도우미 추가

**Interfaces:**
- Consumes: `UserPublicIds.loginIdOf`. 없거나 형식이 틀리면 매물을 못 찾은 것과 같은 오류(상세·수정·삭제 404 `LISTING_NOT_FOUND`, 구매·견적·담기·비교는 매물 404). 로그인 아이디를 넣으면 같은 응답이다.
- 테스트 도우미 `TestUsers.publicIdOf(JdbcTemplate, loginId)` 같은 것 하나(테스트 공용)로 uid 를 읽는다.

- [ ] **Step 1: 실패하는 테스트를 쓴다.** 경로·본문의 판매자 값이 uid 이면 기존대로 동작(상세 200, 수정·삭제 본인만, 구매·견적·담기·비교 성공). 로그인 아이디를 넣으면 404(상세)/매물 404(요청), 없는 uid 와 같은 응답. 내 매물을 uid 로 구매 시도 → 403 `TRADE_OWN_LISTING`(소유자 비교가 변환 뒤에도 맞다). 다량구매 확인 → 담기 왕복이 uid 로 된다. 기존 테스트의 요청 값은 uid 로 바꾼다.
- [ ] **Step 2:** 바꾼 테스트 실행. FAIL 확인.
- [ ] **Step 3:** 구현한다. 컨트롤러가 아니라 서비스 첫 줄에서 변환해(검증 순서·트랜잭션 경계 유지) 로그인 아이디로 이후 로직을 그대로 쓴다.
- [ ] **Step 4:** `./gradlew test` 로 `listing`·`trade` 패키지 전체 PASS 확인.
- [ ] **Step 5:** 커밋 `feat(backend): 판매자 키 요청을 공개용 uid 로 받는다`

### 작업 4: 프론트와 문서

**Files:**
- Modify: `frontend/src/lib/listingDetail.ts`(`LOGIN_ID_RE` → `PUBLIC_ID_RE = /^[A-Z]{2}\d{9}$/`)과 그 테스트·픽스처(`listingDetail.test.ts`·`compare.test.ts`·`listingEdit.test.ts`·`rowEdit.test.ts` 의 `selleruser1` 류를 uid 모양으로), `frontend/e2e/*.spec.ts` 의 매물 주소 정규식을 `UP\d{9}` 로
- Modify: `docs/security.md`, `docs/decisions.md`

- [ ] **Step 1:** `listingDetail.test.ts` 의 `isValidListingPath` 테스트를 uid 형식(통과 `UP261008001`, 거절 로그인 아이디 모양 `keyuser1`·빈 값·21자·경로 문자)으로 바꿔 FAIL 확인 → 정규식을 바꿔 PASS.
- [ ] **Step 2:** `pnpm typecheck && pnpm lint && pnpm test`.
- [ ] **Step 3:** 문서: `security.md` 개인정보 절의 "로그인 아이디 노출"을 "주소·응답에는 uid, 로그인 아이디는 안 나간다"로, `decisions.md` 에 2026-12-02 항목(경계에서만 변환, 이유, 감수: 요청 때 uid→로그인 아이디 조회 1건, uid 는 추측 가능한 형식이라 소유자 검사는 그대로 서버가 한다)을 덧붙이고 앞선 "uid 를 쓰던 곳을 로그인 아이디로" 항목에 `[일부 대체 → 같은 날 공개 경계는 uid]` 를 단다.
- [ ] **Step 4:** `./gradlew check`, 프론트 검사. E2E 는 백엔드가 이 브랜치 코드일 때만(못 돌리면 이유를 PR 에).
- [ ] **Step 5:** 푸시, `dev` 대상 PR. `/code-review` 1번, `/security-review`. 머지는 사용자가 한다.
