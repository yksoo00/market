# 거래·매물 겹침 막기 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 구매·견적·장바구니·매물 수정이 겹칠 때 생기는 가격·재고·상품 불일치를 서버에서 막는다.

**Architecture:** 모듈러 모놀리스 그대로. 서버 규칙(409)이 원본이고 화면은 그 오류를 표시한다. 매물 → 거래 방향 검사는 기존 이벤트(`ListingDeletingEvent` 방식)로 하고 listing 이 trade repository 를 직접 부르지 않는다. 스키마 변경 없음.

**Tech Stack:** Spring Boot 4.1(JPA, Flyway 변경 없음), Next.js 16, Vitest, Testcontainers.

**Spec:** 별도 설계서 없음 — 이 파일 맨 위가 설계다 (CLAUDE.md "중간 크기 기능" 규칙). 근거 대화: 2026-12-02 사용자 결정(아래 "결정").

## 결정 (사용자, 2026-12-02)

| 항목 | 결정 |
|---|---|
| 구매 단가 | 화면에서 본 단가를 같이 보내고, 서버 현재 단가와 다르면 409. 오르든 내리든 같다 |
| 상품(이름·제조사) 변경 | 구매요청·수락된 견적·구매확정이 있으면 불가. 견적요청·견적거절·장바구니·비교만 있으면 허용 |
| 상품 상태·제공가능일 변경 | 구매요청·수락된 견적이 있으면 불가 |
| 거래완료 | 구매자만 (지금 그대로, 변경 없음) |
| 재고 수정 | 수정 화면이 읽은 재고를 같이 보내고 서버 값과 다르면 409 |
| 장바구니 | 자동 삭제 1시간 → 30분. 판매자에게 묶인 수량 표시 추가. 줄 수 한도(100)는 이번에 안 건드림 |

**이번에 안 하는 것 (이유):** 장바구니 줄 수 한도 낮추기 — 엑셀 대량구매가 같은 100줄 기준이다(`CartService.MAX_ITEMS`, `docs/security.md`). 수치를 정해 주면 따로. local/prod 분리 — 사용자가 `ADMIN_LOGIN_IDS` 로 별도 진행 중. 수락된 견적 재요청 막기 — 이미 `QUOTE_IN_PROGRESS`·`QUOTE_ALREADY_ACCEPTED` 로 막혀 있다(2026-12-01).

**기초코드:** 새로 저장하는 정해진 값 없음 (오류 코드는 저장하지 않는다).

## Global Constraints

- 오류 응답 `{ ok:false, code, message }`, 필드가 있으면 `fields`. 새 `ErrorCode` 는 같은 PR 에서 프론트 `messages/*.ts` `errors` 키에 같은 이름으로 문구 추가 (backend.md).
- 사용자에게 보이는 문구는 `frontend/src/messages/` 에만. 컴포넌트 하드코딩 금지.
- 새 API 는 `bruno/` 요청 파일을 같은 PR 에 추가, 바뀐 요청 본문은 기존 파일 수정.
- 테스트 이름은 한국어 `@DisplayName`. 코드를 바꾸면 해당 테스트도 같이 바꾼다.
- 브랜치는 `dev` 에서 작업마다 따로 (`fix/…`, `feat/…`). 작업 트리에 사용자의 미커밋 변경(`CLAUDE.md`, `.env.example`)이 있으므로 worktree 에서 한다. 푸시·PR 까지만, 머지는 사용자.
- 검증: 백엔드 `./gradlew test --tests "<바꾼 영역>"`, 프론트 `pnpm typecheck && pnpm lint && pnpm exec vitest run <파일>`. PR 직전에 `./gradlew check` 1번.
- 결정을 바꾸는 작업은 `docs/decisions.md` 에 덧붙인다 (기존 항목 지우지 않음). 한글 파일은 필요한 줄만 국소 수정.

## Review Focus

1. 구매 중 단가 변경: 비교는 `lockForTrade` 로 매물을 잠근 뒤 한다. 단가가 다르면 거래 행·재고가 하나도 안 바뀐다.
2. 장바구니 줄로 하는 구매(`cartTradeId`)도 같은 단가 검사를 받고, 409 면 그 줄과 묶은 수량이 그대로다.
3. 재고 수정: `seenStockQuantity` 생략 + `stockQuantity` 변경 → 409(안전한 쪽). `stockQuantity` 를 안 바꾼 수정은 `seen` 없이 통과.
4. 상품 잠금: 이름·제조사를 같은 값으로 보내 `prod_id` 가 안 바뀌면 통과. 구매확정 하나만 있어도 막힌다. 대기 견적·거절 견적·장바구니만 있으면 통과.
5. 30분 경계: 29분 된 줄은 남고 31분 된 줄은 정리된다. 30분 지난 줄의 수량 변경은 404.

---

### Task 1: 장바구니 자동 삭제 30분  (브랜치 `fix/cart-30min`)

**Files:**
- Modify: `backend/src/main/java/com/company/market/trade/service/CartService.java` (`EXPIRE_AFTER`, 주석의 "1시간")
- Modify: `backend/src/main/java/com/company/market/trade/service/CartExpiryJob.java` (주석)
- Modify: `frontend/src/lib/cart.ts` (`remainingMinutes` 의 60 → 30, 주석)
- Modify: `frontend/src/messages/cart.ts`(줄 15, 49), `frontend/src/messages/buyBulk.ts`(줄 170, 173): "1시간" → "30분"
- Modify: `frontend/src/components/cart/CartView.tsx`, `CartCardList.tsx` (주석의 "1시간")
- Modify: `docs/security.md`(장바구니 자동 삭제 줄), `docs/decisions.md`(새 항목)
- Test: `backend/src/test/java/com/company/market/trade/controller/CartApiTest.java`, `frontend/src/lib/cart.test.ts`

**Interfaces:**
- Produces: `CartService.EXPIRE_AFTER == Duration.ofMinutes(30)`. 프론트 `remainingMinutes(addedAt, now)` 가 30 기준 남은 분을 돌려준다.

- [ ] **Step 1: 실패하는 테스트.** `CartApiTest` 에 `@DisplayName("30분이 안 된 줄은 남고 30분이 지난 줄만 정리된다")` — 줄 둘을 만들어 `reg_date` 를 각각 UTC 기준 20분 전·40분 전으로 바꾸고 `carts.expire(fresh)` false, `carts.expire(old)` true, `old` 의 묶인 수량이 풀린다. `cart.test.ts` 의 `remainingMinutes` 기대값을 30 기준으로 (`at(10,0)` → 30, `at(10,25)` → 5, `at(10,30)` → 0).
- [ ] **Step 2: 실행해 실패 확인.** `./gradlew test --tests "*CartApiTest"`, `pnpm exec vitest run src/lib/cart.test.ts` → 새 기대에서 FAIL.
- [ ] **Step 3: 구현.** 위 Files 의 상수·문구·주석 수정. 기존 `minusHours(2)` 테스트는 그대로 유효.
- [ ] **Step 4: 통과 확인.** 같은 명령 PASS + `pnpm typecheck && pnpm lint`. `git grep "1시간"` 으로 장바구니 관련 남은 곳 없는지 본다 (약관 `terms.ts` 의 "1일 24시간" 은 무관).
- [ ] **Step 5: 커밋.** `fix(backend): 장바구니 자동 삭제를 30분으로` (프론트 문구·문서는 같은 커밋 가능 — 한 가지 변경).

### Task 2: 구매 단가 불일치 거절  (브랜치 `fix/purchase-price-check`)

**Files:**
- Modify: `backend/.../common/exception/ErrorCode.java` — `TRADE_PRICE_CHANGED(HttpStatus.CONFLICT, "매물 단가가 바뀌었습니다. 새 단가를 확인해 주세요.")` (`// 거래` 묶음)
- Modify: `backend/.../trade/dto/TradeCreateRequest.java` — `@NotNull @Min(0) Integer seenUnitPrice` 추가, 5개 인자 보조 생성자는 `seenUnitPrice` 를 받도록 바꾼다
- Modify: `backend/.../trade/service/TradeService.java` `request(...)` — `lockForTrade` 직후(자기 매물·거래완료 검사 다음)에 `if (!req.seenUnitPrice().equals(listing.salesUnitPrice())) throw new ApiException(ErrorCode.TRADE_PRICE_CHANGED);`
- Modify: `frontend/src/types/trade.ts` `TradeCreateRequest.seenUnitPrice: number`
- Modify: `frontend/src/components/trade/PurchaseDialog.tsx` — `tradesApi.create` 에 `seenUnitPrice: detail.salesUnitPrice ?? 0`. `TRADE_PRICE_CHANGED` 면 기존 `attempt` 증가로 매물을 다시 읽고 `notice` 에 문구를 보여 새 단가로 재확인하게 한다 (재고 부족 때와 같은 방식)
- Modify: `frontend/src/messages/trade.ts` `errors.TRADE_PRICE_CHANGED`
- Modify: `bruno/trades/` 구매요청 파일 본문, `docs/decisions.md`
- Test: `TradeApiTest.java` + `TradeMailTest`, `CartApiTest`, `CompareApiTest`, `DevTableCascadeTest` 의 구매요청 호출에 `seenUnitPrice` 추가

**Interfaces:**
- Produces: `TradeCreateRequest(String sellerId, String regDate, Integer orderQuantity, String reqDeliDate, String remarks, String cartTradeId, Integer seenUnitPrice)` — 필드 순서는 구현자가 정하되 모든 호출을 같이 고친다. 단가 불일치 응답 `409 TRADE_PRICE_CHANGED`.

- [ ] **Step 1: 실패하는 테스트 (`TradeApiTest`).**
  - `@DisplayName("화면에서 본 단가가 지금 매물 단가와 다르면 409 — 거래 행도 재고도 안 바뀐다")`: 매물 단가를 올린 뒤 옛 단가로 요청 → 409, `code=TRADE_PRICE_CHANGED`, `trd_trade_info` 행 수와 `stock_quantity` 가 그대로.
  - `@DisplayName("단가가 내려가도 본 단가와 다르면 같게 409")`.
  - `@DisplayName("본 단가가 없으면 400 필드 오류")`: `fields.seenUnitPrice` 가 있다.
  - `@DisplayName("장바구니 줄로 구매해도 단가가 다르면 409 — 줄과 묶은 수량이 그대로")`.
- [ ] **Step 2: 실행해 실패 확인.** `./gradlew test --tests "*TradeApiTest"` → 컴파일 오류 또는 FAIL.
- [ ] **Step 3: 백엔드 구현.** 위 Files 대로. 기존 테스트의 구매 호출은 현재 매물 단가를 `seenUnitPrice` 로 보내도록 한 곳(헬퍼)에서 고친다.
- [ ] **Step 4: 프론트 구현 + 검증.** `pnpm typecheck && pnpm lint && pnpm test`. 단가가 바뀐 매물에서 모달을 열어 둔 채 단가를 바꾼 뒤 [구매] → 새 단가로 다시 표시되고 구매는 만들어지지 않는지 브라우저에서 확인 (결과 보고에 적는다).
- [ ] **Step 5: 커밋.** `fix(backend): 구매요청에 본 단가를 받아 달라졌으면 409`, `fix(frontend): 구매 모달이 본 단가를 보내고 달라지면 다시 보여 줌`.

### Task 3: 재고 수정 충돌 거절  (브랜치 `fix/stock-edit-conflict`)

**Files:**
- Modify: `ErrorCode.java` — `LISTING_STOCK_CHANGED(HttpStatus.CONFLICT, "재고가 그 사이 바뀌었습니다. 새로 불러온 뒤 다시 수정해 주세요.")` (`// 매물` 묶음)
- Modify: `backend/.../listing/dto/ListingUpdateRequest.java` — 선택 필드 `@Min(0) @Max(100_000) Integer seenStockQuantity`
- Modify: `backend/.../listing/service/ListingService.java` `update(...)` — `lockOwned` 직후 `if (req.stockQuantity() != null && !Objects.equals(req.seenStockQuantity(), listing.getStockQuantity())) throw new ApiException(ErrorCode.LISTING_STOCK_CHANGED);`
- Modify: `frontend/src/types/listing.ts`(요청 타입, 줄 164 근처), `frontend/src/lib/listingEdit.ts` `diffToUpdateRequest` — `stockQuantity` 가 바뀌어 보낼 때 `seenStockQuantity: initial.stockQuantity === "" ? undefined : Number(initial.stockQuantity)` 도 같이
- Modify: `frontend/src/components/listing/ListingEditForm.tsx` — `LISTING_STOCK_CHANGED` 면 매물을 다시 읽어 폼 초기값을 갱신하고 `messages/listing.ts` `errors` 문구 표시
- Modify: `bruno/listings/` 수정 요청, `docs/decisions.md`
- Test: `ListingApiTest.java`, `frontend/src/lib/listingEdit.test.ts`

**Interfaces:**
- Produces: `PATCH /api/v1/listings/...` 요청의 선택 필드 `seenStockQuantity`. `stockQuantity` 를 바꾸는 요청에서 서버 재고와 다르면(생략 포함) `409 LISTING_STOCK_CHANGED`.

- [ ] **Step 1: 실패하는 테스트.**
  - `ListingApiTest` `@DisplayName("재고를 고칠 때 본 재고가 지금과 다르면 409 — 재고는 그대로")`: 매물 재고를 10 → 7 로 바꿔 둔 뒤 `seenStockQuantity=10, stockQuantity=12` → 409, DB 재고 7.
  - `@DisplayName("본 재고가 같으면 재고 수정이 된다")`, `@DisplayName("재고를 안 바꾼 수정은 본 재고 없이도 통과")`, `@DisplayName("재고를 바꾸는데 본 재고가 없으면 409")`.
  - `listingEdit.test.ts`: 재고를 바꾸면 요청에 `seenStockQuantity` 가 처음 값으로 들어가고, 안 바꾸면 키가 없다.
- [ ] **Step 2: 실패 확인.** `./gradlew test --tests "*ListingApiTest"`, `pnpm exec vitest run src/lib/listingEdit.test.ts`.
- [ ] **Step 3: 구현.** 위 Files 대로.
- [ ] **Step 4: 통과 확인.** 같은 명령 + `pnpm typecheck && pnpm lint`.
- [ ] **Step 5: 커밋.** `fix(backend): 재고 수정 때 본 재고가 달라졌으면 409`, `fix(frontend): 재고 수정이 본 재고를 보내고 충돌이면 다시 읽음`.

### Task 4: 거래 중 매물 상품·조건 잠금  (브랜치 `fix/listing-trade-lock`)

**Files:**
- Modify: `ErrorCode.java` — `LISTING_PRODUCT_LOCKED(HttpStatus.CONFLICT, "구매요청·수락된 견적·구매확정이 있는 매물은 상품을 바꿀 수 없습니다.")`, `LISTING_TERMS_LOCKED(HttpStatus.CONFLICT, "구매요청이나 수락된 견적이 있는 매물은 상품 상태와 제공가능일을 바꿀 수 없습니다.")`
- Create: `backend/.../listing/service/ListingTermsChangingEvent.java` — `record ListingTermsChangingEvent(String sellerId, String regDate, String prodId)`
- Modify: `ListingService.update(...)` — 상품 상태 또는 제공가능일이 실제로 달라질 때(저장값과 비교, 납기일은 기존 `normalizeDateOrKeep` 비교 방식) `applyUpdate` 앞에서 이벤트 발행
- Modify: `backend/.../trade/service/TradeListingCleanup.java` — `onListingProductChanged` 맨 앞에서 상태 `REQUESTED`·`QUOTE_ACCEPTED`·`CONFIRMED` 거래 행이 있으면 `ApiException(LISTING_PRODUCT_LOCKED, message, fields{prodName, prodBrand})`; 새 `@EventListener onListingTermsChanging` 는 `REQUESTED`·`QUOTE_ACCEPTED` 가 있으면 `LISTING_TERMS_LOCKED`(필드 `prodState`·`deliveryDate`). 존재 검사는 기존 `TradeInfoRepository.existsBySellerIdAndProdRegDateAndProdIdAndTradeStatsIn` 재사용
- Modify: `frontend/src/messages/listing.ts` `errors` 두 키, `ListingEditForm.tsx` (필드 오류는 기존 `fields` 처리 경로)
- Modify: `docs/decisions.md` — 2026-10-27 "상품이 바뀌면 거래 행 prod_id 따라감" 을 뒤집지 않고 "그 전에 잠근다"로 덧붙임
- Test: `ListingApiTest.java`

**Interfaces:**
- Produces: 이름·제조사 변경 요청은 해당 거래가 있으면 `409 LISTING_PRODUCT_LOCKED`, 상태·제공가능일 변경은 `409 LISTING_TERMS_LOCKED`. 롤백되므로 매물은 그대로.

- [ ] **Step 1: 실패하는 테스트 (`ListingApiTest`, 거래 행은 jdbc 로 넣는다).**
  - `@DisplayName("구매확정·구매요청·수락된 견적이 있으면 상품을 바꿀 수 없다")` — 세 상태 각각 409 `LISTING_PRODUCT_LOCKED`, `prod_id` 와 거래 행의 `prod_id` 그대로.
  - `@DisplayName("견적요청·견적거절·장바구니·비교만 있으면 상품을 바꿀 수 있다")`.
  - `@DisplayName("같은 이름·제조사를 다시 보내 상품이 안 바뀌면 거래가 있어도 통과")`.
  - `@DisplayName("구매요청이나 수락된 견적이 있으면 상품 상태·제공가능일을 바꿀 수 없다")`, `@DisplayName("대기 견적만 있으면 상품 상태·제공가능일을 바꿀 수 있다")`.
  - `@DisplayName("거래가 있어도 단가·재고·설명은 바꿀 수 있다")`.
- [ ] **Step 2: 실패 확인.** `./gradlew test --tests "*ListingApiTest"`.
- [ ] **Step 3: 구현.** 위 Files 대로. 이벤트 리스너가 던지면 같은 트랜잭션이 롤백되는 기존 방식(`ListingDeletingEvent`)과 같다.
- [ ] **Step 4: 통과 확인.** 같은 명령 + 프론트 `pnpm typecheck && pnpm lint`. 수정 화면에서 잠긴 매물을 저장해 필드 옆 문구가 뜨는지 확인.
- [ ] **Step 5: 커밋.** `feat(backend): 거래 중인 매물의 상품·조건 변경을 막음`, `feat(frontend): 잠긴 매물 수정 오류 문구`.

### Task 5: 판매자에게 묶인 수량 표시  (브랜치 `feat/held-quantities`)

**Files:**
- Modify: `TradeInfoRepository.java` — `List<Object[]> sumHeldBySellerGroupByListing(String sellerId, Collection<TradeStats> stats)` → `[prodRegDate, sum(orderQuantity)]` (`countBySellerGroupByListing` 와 같은 모양)
- Modify: `TradeService.java` — `Map<String, Long> heldQuantities(String sellerId)` (상태 `CART`·`QUOTE_ACCEPTED`·`REQUESTED`; 기존 `HOLDING_STATS` 재사용)
- Modify: `TradeController.java` — `GET /api/v1/trades/held-quantities` → `ApiResponse<Map<String, Long>>` (키 = 매물 regDate, `pending-counts` 와 같은 이유로 매물 응답에 안 넣는다)
- Create: `bruno/trades/held-quantities.bru`
- Modify: `frontend/src/lib/api/trades.ts`(`heldQuantities`), `frontend/src/types/trade.ts`(`HeldQuantities = Record<string, number>`), `frontend/src/lib/tradeCounts.ts`(`heldLabel(held, regDate): string | null`), `frontend/src/messages/trade.ts`, `SearchResults.tsx`(pendingCounts 와 같은 방식으로 읽기), `ResultList.tsx`(내 매물 범위에서 재고 옆 "묶임 N")
- Test: `TradeApiTest.java`, `frontend/src/lib/tradeCounts.test.ts`

**Interfaces:**
- Produces: `GET /api/v1/trades/held-quantities` → `{ "<regDate>": <묶인 합계> }`, 내 매물만, 묶인 게 없는 매물은 키 없음. `heldLabel(held, regDate)` — 0·없음이면 null, 아니면 messages 문구.

- [ ] **Step 1: 실패하는 테스트.** `TradeApiTest` `@DisplayName("내 매물별 묶인 수량 — 장바구니·수락된 견적·구매요청의 합계, 견적요청·구매확정은 빼고 남의 매물도 뺀다")`; 로그인 안 하면 401. `tradeCounts.test.ts`: 0·없음 → null, 있으면 N 이 들어간 문구.
- [ ] **Step 2: 실패 확인.** `./gradlew test --tests "*TradeApiTest"`, `pnpm exec vitest run src/lib/tradeCounts.test.ts`.
- [ ] **Step 3: 구현.** 위 Files 대로. 표시는 `pendingLabel` 이 보이는 자리(내 판매 범위)와 같은 조건에서만.
- [ ] **Step 4: 통과 확인.** 같은 명령 + `pnpm typecheck && pnpm lint`. 넓은 화면 2·3분할과 모바일 390px 에서 재고 칸이 안 깨지는지 확인 (frontend.md 체크리스트 — 새 화면·모달은 없음).
- [ ] **Step 5: 커밋.** `feat(backend): 판매자 매물별 묶인 수량 API`, `feat(frontend): 내 매물 재고 옆에 묶인 수량 표시`.

## 마무리 (PR 마다)

- [ ] `./gradlew check` 1번, `pnpm typecheck && pnpm lint && pnpm test`.
- [ ] 푸시 후 PR(대상 `dev`). 본문: 무엇을·왜·확인 방법·"기초코드 후보 없음". PR 열고 `/code-review` 1번, 지적 반영 후 재검사.
- [ ] Task 2·4 는 거래·매물 권한 규칙을 건드리므로 `/security-review` 는 diff 에 권한 검사 변경이 있을 때만(소유자 검사 변경은 없음 — 생략 예상, 결과 보고에 적는다).
- [ ] E2E: 구매 흐름 spec 1번(Task 2 PR 직전), 시간 초과는 재실행 1번.
