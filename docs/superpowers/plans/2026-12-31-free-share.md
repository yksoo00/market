# 무료나눔 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans (인라인 구현). Steps use checkbox (`- [ ]`) syntax.

**Goal:** 등록단가 0원 매물을 "무료나눔"으로 보이고, 견적을 막고, 나눔 거래는 판매자가 거래완료를 누르게 한다 (이슈표 44).

**Architecture:** DB 변경 없음. 판정은 값 하나 — 매물은 `salesUnitPrice === 0`, 거래는 요청 때 저장한 `orderUnitPrice === 0`. 서버는 `TradeService` 두 곳(완료 권한, 견적 요청)과 메일 문구만, 프론트는 판정 함수 `isFreeShare` + 배지 부품 `FreeShareBadge` 하나를 가격이 찍히는 곳마다 쓴다.

**Tech Stack:** Spring Boot 4.1 / Java 21, Next.js 16, Vitest, Playwright.

**Spec:** `docs/superpowers/specs/2026-11-30-free-share-design.md`

## Global Constraints

- 브랜치 `feat/free-share` (PR 대상 `dev`). 마이그레이션 없음.
- 배지: 높이 20, radius 5, 11/700, `green` 채움 + 흰 글자 "무료나눔".
- 견적 거절 문구: "무료나눔 매물은 견적을 보낼 수 없습니다." (서버), "무료나눔은 견적을 보낼 수 없어요" (프론트 장바구니·비교 안내).
- 거래완료 권한: 주문 단가 0 → 판매자만, 그 외 → 구매자만. 어긋나면 403 `FORBIDDEN`.
- 사용자 문구는 `frontend/src/messages/` 에만.
- 1인 수량 제한·신청 선택·쪽지는 하지 않는다.

## Review Focus

1. 요청 뒤 판매자가 매물 단가를 0↔유료로 바꾼 거래 — 완료 권한은 주문 단가를 따라야 한다 (Task 1 테스트).
2. 수락된 견적에서 구매한 거래 — 단가 ≥ 1 이라 일반 거래 (Task 1 테스트로 일반 경로 확인).
3. 견적이 이미 진행 중인 매물을 판매자가 0원으로 바꿈 — 진행 중 견적은 그대로 두고 새 요청·재요청만 막는다 (Task 1 테스트: 재요청 거절).
4. 장바구니에 유료 매물과 나눔 매물을 섞어 [견적] — 나눔만 안내와 함께 빠지고 나머지는 보낸다 (Task 4).
5. 거래완료 메일 — 나눔 거래는 구매자가 받으므로 "판매자가 전달을 완료했어요" (Task 1 테스트).

---

### Task 1: 서버 — 완료 권한, 견적 차단, 메일 문구

**Files:**
- Modify: `backend/src/main/java/com/company/market/trade/service/TradeService.java` (`complete` ~293, `requestQuotes` ~172)
- Modify: `backend/src/main/java/com/company/market/common/exception/ErrorCode.java`
- Modify: `backend/src/main/java/com/company/market/trade/service/TradeMailComposer.java` (`PURCHASE_CONFIRMED`)
- Test: `backend/src/test/java/com/company/market/trade/controller/TradeApiTest.java`, `QuoteApiTest.java`, `TradeMailTest.java`

**Interfaces:**
- Produces: `ErrorCode.FREE_SHARE_NO_QUOTE(HttpStatus.CONFLICT, "무료나눔 매물은 견적을 보낼 수 없습니다.")`

- [ ] **Step 1: 실패 테스트**
  - `TradeApiTest.freeShareCompletedBySellerOnly`: 0원 매물 구매요청 → 구매자 complete 403, 제3자 403, 판매자 200 + 상태 `구매확정` + 거래이력 금액 0.
  - `TradeApiTest.paidTradeStillCompletedByBuyer`: 판매자 complete 403 (기존 동작 고정).
  - `TradeApiTest.completeFollowsOrderPriceNotListingPrice`: 유료 요청 뒤 매물 단가를 0으로 바꾸면 구매자 200, 판매자 403. 반대로 0원 요청 뒤 유료로 바꾸면 판매자 200.
  - `QuoteApiTest.freeShareRejectsQuote`: 0원 매물에 견적 요청 409 `FREE_SHARE_NO_QUOTE`, 거래 행·재고 변화 없음. 거절된 견적이 있는 매물을 0원으로 바꾼 뒤 재요청도 409.
  - `TradeMailTest.freeShareConfirmMailGoesToBuyer`: 나눔 거래 완료 메일 수신자 = 구매자, 본문에 "판매자가 전달을 완료".
- [ ] **Step 2: 실행해 실패 확인** — `./gradlew test --tests "*TradeApiTest" --tests "*QuoteApiTest" --tests "*TradeMailTest"` → 위 5개 FAIL
- [ ] **Step 3: 구현**
  - `complete`: `String allowed = trade.getOrderUnitPrice() == 0 ? trade.getSellerId() : trade.getUserId();` 다르면 `FORBIDDEN`. 주석에 2026-10-15 결정의 예외(이슈 44)를 적는다.
  - `requestQuotes`: 매물 조회 직후 `listing.salesUnitPrice() == 0` 이면 `FREE_SHARE_NO_QUOTE` (자기 매물·판매완료 검사 다음).
  - `TradeMailComposer` `PURCHASE_CONFIRMED`: `e.unitPrice() == 0` 이면 제목 "[커널마켓] 나눔이 완료됐어요 — …", 본문 "판매자가 전달을 완료했어요. 상대: …". 메일에 쓰는 단가가 주문 단가인지 먼저 확인하고, 아니면 이벤트의 주문 단가로 판정.
- [ ] **Step 4: 통과 확인** — 같은 명령 → PASS
- [ ] **Step 5: 커밋** `feat(backend): 무료나눔 — 판매자 거래완료, 견적 차단`

### Task 2: 프론트 판정·처리 버튼

**Files:**
- Create: `frontend/src/lib/freeShare.ts`, `frontend/src/lib/freeShare.test.ts`
- Modify: `frontend/src/lib/tradeActions.ts`, `frontend/src/lib/tradeActions.test.ts`

**Interfaces:**
- Produces: `isFreeShare(price: number | null | undefined): boolean` (0 일 때만 true)
- Produces: `rowActions(item: Pick<Trade, "tradeStats" | "adjustCount" | "listingCompleted" | "orderUnitPrice">, asBuyer)` — `requested` 이고 나눔이면 구매자 `["cancel"]`, 판매자 `["complete", "cancel"]`

- [ ] **Step 1: 실패 테스트** — `isFreeShare(0)` true, `(1)`·`(null)` false. `rowActions` requested × 나눔/일반 × 구매자/판매자 4경우.
- [ ] **Step 2: 실패 확인** — `pnpm exec vitest run src/lib/freeShare.test.ts src/lib/tradeActions.test.ts`
- [ ] **Step 3: 구현.** `rowActions` 를 부르는 곳(TradeList 등)이 `orderUnitPrice` 를 넘기는지 typecheck 로 확인.
- [ ] **Step 4: 통과 확인** + `pnpm typecheck`
- [ ] **Step 5: 커밋** `feat(frontend): 무료나눔 판정과 처리 버튼`

### Task 3: 배지 — 목록·상세·장바구니·비교·활동내역

**Files:**
- Create: `frontend/src/components/common/FreeShareBadge.tsx`
- Modify: `frontend/src/messages/listing.ts` (`freeShare: "무료나눔"` 등), `components/search/ResultList.tsx` (표 85행 셀, 카드 517행), `components/listing/ListingSummaryCard.tsx` (제목 옆 + 정보 표 `unitPrice` 행), `components/cart/CompareView.tsx` (`unitPrice` 행), `components/cart/CartCard.tsx` (단가·합계), `components/trade/TradeList.tsx` (표·카드 단가·금액)

**Interfaces:**
- Consumes: `isFreeShare`
- Produces: `<FreeShareBadge />` (props 없음)

- [ ] **Step 1:** 부품 작성. 가격 칸은 `isFreeShare(price) ? <FreeShareBadge /> : formatPrice(price)`. 나눔이면 합계·금액 칸도 배지 대신 "-" 가 아니라 배지 하나만(합계 줄은 상세에서 숨김).
- [ ] **Step 2:** `infoRows` 는 문자열을 그대로 두고, `ListingSummaryCard`·`CompareView` 가 `row.key === "unitPrice"` 이고 나눔일 때 배지를 그린다 (InfoRow 타입을 바꾸지 않아 다른 쓰임에 영향 없음).
- [ ] **Step 3:** `pnpm typecheck && pnpm lint && pnpm test`
- [ ] **Step 4: 커밋** `feat(frontend): 무료나눔 배지`

### Task 4: 상세 버튼·견적 숨김·장바구니 견적 제외·안내 문구

**Files:**
- Modify: `components/listing/ListingActions.tsx` (나눔이면 [견적] 숨김, [구매] → [나눔 받기]), `components/trade/PurchaseDialog.tsx` (완료 창 문구), `components/cart/CartCardList.tsx` (`quoteSelected` 에서 나눔 매물 제외 + 안내), 비교 화면의 견적 선택도 같은 처리, `components/trade/TradeList.tsx` (판매자 [거래완료] 확인 문구 "물건을 전달하셨나요?"), `messages/trade.ts`

- [ ] **Step 1:** 문구 추가 — `purchase.freeDoneTitle: "나눔을 요청했어요"`, `freeDoneMessage: "판매자가 물건을 전달하면 거래완료를 눌러요.\n확정 전에는 누구나 취소할 수 있어요."`, `list.freeCompleteConfirm: "물건을 전달하셨나요?"`, `quote.freeShareExcluded: "무료나눔은 견적을 보낼 수 없어요"`, `detail.freeShareBuy: "나눔 받기"`.
- [ ] **Step 2:** 장바구니 선택이 나눔만이면 견적 창을 열지 않고 안내만, 섞였으면 나눔을 빼고 안내 후 나머지로 연다.
- [ ] **Step 3:** `pnpm typecheck && pnpm lint && pnpm test`
- [ ] **Step 4: 커밋** `feat(frontend): 나눔 받기 버튼과 나눔 거래 안내`

### Task 5: 등록·수정 토글, 검색 [무료나눔만]

**Files:**
- Modify: `components/listing/ListingForm.tsx`, `components/listing/ListingEditForm.tsx` (단가 옆 토글: 켜면 0 고정·입력 불가, 끄면 빈 칸), `components/search/searchFilterFields.tsx` 또는 필터 바 (칩 [무료나눔만] = `maxPrice=0`, `minPrice` 제거. 가격 칩과 서로 덮어씀), `messages/listing.ts`, `messages/search.ts`
- Test: `frontend/src/lib/search.test.ts` (토글 값 → 쿼리), 폼 검증 테스트가 있으면 토글 켬 → `salesUnitPrice: 0` 통과

- [ ] **Step 1: 실패 테스트** — 검색 쿼리 만들기에서 무료나눔만 = `maxPrice=0` 이고 `minPrice` 없음.
- [ ] **Step 2: 실패 확인** → 구현 → 통과
- [ ] **Step 3:** `pnpm typecheck && pnpm lint && pnpm test`
- [ ] **Step 4: 커밋** `feat(frontend): 무료나눔 등록 토글과 검색 필터`

### Task 6: E2E·문서

**Files:**
- Create: `frontend/e2e/free-share.spec.ts`
- Modify: `docs/security.md` (완료 권한·견적 차단), `docs/design.md` (배지), `bruno/` 해당 없음(새 API 없음)
- 결정 기록 `docs/decisions.md` "2026-12-31 무료나눔" 은 dev 에 직접 커밋 (2026-10-15 의 예외)

- [ ] **Step 1:** spec — 판매자 토글로 등록 → 검색 목록 배지 → 상세 배지·[견적] 없음·[나눔 받기] → 구매자 활동내역에 [거래완료] 없음 → 판매자 [거래완료] → 구매자 거래이력에 1줄.
- [ ] **Step 2:** `node node_modules/@playwright/test/cli.js test e2e/free-share.spec.ts` → PASS
- [ ] **Step 3:** 문서 반영, 커밋 `test(frontend): 무료나눔 E2E` / `docs: 무료나눔 권한·배지`
- [ ] **Step 4:** 푸시 → PR → `/code-review` → `/security-review`(권한 검사 변경 있음)
