# 견적 조정 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 판매자와 구매자가 견적의 단가·납품희망일을 합쳐 3번까지 조정할 수 있게 한다.

**Architecture:** 같은 `trd_trade_info` 행을 덮어쓰고 `adjust_count` 로 횟수와 차례를 정한다. 모든 상태 변경은 `adjust_count` 를 조건에 넣은 갱신·삭제 또는 행 잠금으로 겹침을 막는다. 화면은 `rowActions` 한 곳에서 버튼을 정한다.

**Tech Stack:** Spring Boot 4.1, Spring Data JPA, PostgreSQL 16, Next.js 16, zod, Vitest (새 의존성 없음)

**Spec:** `docs/superpowers/specs/2026-12-01-quote-adjust-design.md`

## Global Constraints

- 브랜치 `feat/quote-adjust`, 작업 폴더 `c:\market-quote`. DB 마이그레이션 없음. `adjust_count` 가 null 이면 0.
- 조정 최대 3번. 짝수는 판매자 차례, 홀수는 구매자 차례. 상태는 `견적요청` 그대로.
- 단가 1 이상, 거래 행 `salesUnitPrice` 이하, 단가×수량은 int 범위. 납품희망일은 오늘(한국) 이후. 둘 중 하나는 바뀌어야 한다.
- 사용자 id 는 인증 정보에서만. 남의 거래는 404.
- 문구(그대로): `QUOTE_IN_PROGRESS` "이미 협상 중인 견적이 있습니다. 구매내역에서 조정하거나 취소한 뒤 다시 요청해 주세요." / `QUOTE_ALREADY_ACCEPTED` "이미 수락된 견적이 있습니다. 구매내역에서 구매하거나 취소한 뒤 다시 요청해 주세요." / `QUOTE_ADJUST_LIMIT` "조정은 3번까지 할 수 있습니다." / 변화 없음 "단가나 납품희망일을 바꿔 주세요." (모두 409, 마지막만 400 `fields.orderUnitPrice`)
- 화면 문구는 `frontend/src/messages/`. [수락]·[조정]·[거절]은 아이콘 + 글자 (`lucide-react` 가 이미 있으면 사용. 없으면 인라인 SVG, 의존성 추가 금지).
- 금액 범위 제한, 바뀐 값 표시, 이력, 일괄 조정, 72시간 처리는 만들지 않는다.

## Review Focus

- 오래 열어 둔 화면에서 [수락]: 낡은 `adjustCount` 는 409 이고 재고가 묶이지 않아야 한다 (Task 2).
- 판매자 [취소]와 구매자 [조정]이 겹침: 구매자 조정이 먼저면 판매자 차례가 되어 취소로 행이 지워지지 않아야 한다 (Task 2).
- 재요청과 [수락]이 겹침: 수락된 행이 덮어써지지 않아야 한다 (Task 1).
- 요청 때의 납품희망일이 지난 뒤 단가만 조정: 날짜 오류가 해당 칸에 보여야 한다. 지난 날짜로는 보낼 수 없다 (Task 2·4).
- 조정 후 등록단가보다 큰 값을 화면 우회로 전송: 400 (Task 2).

---

### Task 1: `adjust_count` 연결과 재요청 제한

**Files:**
- Modify: `backend/src/main/java/com/company/market/trade/domain/TradeInfo.java`, `repository/TradeInfoRepository.java`, `service/TradeService.java`(`requestQuotes`), `dto/TradeResponse.java`, `common/exception/ErrorCode.java`
- Test: `backend/src/test/java/com/company/market/trade/controller/QuoteApiTest.java` (장바구니 경로는 `CartApiTest.java`)

**Interfaces:**
- Produces: `TradeInfo` 필드 `Integer adjustCount = 0` 과 `int adjustCount()`(null → 0). `requote(...)` 는 0 으로 되돌린다 (`convertCartToQuote` 도 이 경로).
- Produces: `TradeResponse` 마지막에 `int adjustCount`.
- Produces: `ErrorCode.QUOTE_IN_PROGRESS`, `QUOTE_ALREADY_ACCEPTED`, `QUOTE_ADJUST_LIMIT`.
- Produces: `@Lock(PESSIMISTIC_WRITE) Optional<TradeInfo> findQuoteForUpdate(userId, sellerId, prodRegDate, prodId, type, stats)` — `requestQuotes` 의 기존 행 조회를 대체한다. 처음 읽을 때 잠가야 오래된 상태를 보지 않는다.

- [ ] **Step 1: 실패하는 테스트**
  - `requoteWhilePendingIsRejected`: 두 번째 요청 409 `QUOTE_IN_PROGRESS`, 단가·날짜 불변.
  - `requoteWhileAcceptedIsRejected`: 409 `QUOTE_ALREADY_ACCEPTED`, 상태 `견적수락`, 매물 재고 불변.
  - `requoteAfterRejectStartsOver`: `adjust_count` 를 3 으로 만든 거절 행 → 201, 같은 거래ID, `adjust_count` 0, 응답 `adjustCount` 0.
  - `oneBlockedItemSavesNothing`: 두 매물 중 하나가 협상 중이면 새 행 0개.
  - `blockedQuoteKeepsCartRow` (`CartApiTest`): 장바구니 줄과 묶인 재고가 그대로.
  - 덮어쓰기·수락 뒤 재요청 해제를 기대하는 기존 테스트는 위 규칙으로 바꾼다.
- [ ] **Step 2:** `./gradlew test --tests "*QuoteApiTest" --tests "*CartApiTest"` → 새 테스트 FAIL
- [ ] **Step 3: 구현.** 기존 행이 `견적요청`·`견적수락`이면 `ApiException` 을 던진다(트랜잭션 전체 롤백). 수락 재요청의 `releaseStock` 분기를 지운다. 동시 새 요청의 `QUOTE_ALREADY_REQUESTED` 는 그대로.
- [ ] **Step 4:** 같은 명령 → PASS
- [ ] **Step 5: 커밋** `feat(backend): 협상 중·수락된 견적은 재요청을 막는다`

### Task 2: 조정 API 와 차례 권한

**Files:**
- Create: `trade/dto/QuoteAdjustRequest.java`, `trade/dto/QuoteReplyTurnRequest.java`, `trade/service/QuoteTurns.java`, `backend/src/test/java/com/company/market/trade/controller/QuoteAdjustApiTest.java`
- Modify: `controller/TradeController.java`, `service/TradeService.java`(`reply`, `cancel`), `service/QuoteBulkService.java`, `repository/TradeInfoRepository.java`
- Test: 기존 `accept`/`reject` 를 부르는 테스트(`QuoteApiTest`, `TradeApiTest`, `TradeMailTest`, `TradeActivityApiTest`, `CartApiTest`)에 본문 추가, `QuoteBulkReplyApiTest`
- Docs: `bruno/trades/` 의 accept·reject 수정, `quote-adjust.bru` 추가 (실제 폴더는 기존 accept 요청 위치를 따른다)

**Interfaces:**
- Produces: `record QuoteAdjustRequest(@NotNull @Positive Integer orderUnitPrice, @NotBlank String reqDeliDate, @NotNull @Min(0) Integer adjustCount)`
- Produces: `record QuoteReplyTurnRequest(@NotNull @Min(0) Integer adjustCount)` — accept·reject 본문 (필수)
- Produces: `QuoteTurns.MAX_ADJUST = 3`, `static String turnUserId(TradeInfo t)` (짝수 `sellerId`, 홀수 `userId`)
- Produces: `POST /api/v1/trades/{tradeId}/adjust` → `TradeResponse`
- Produces: repository `int adjustQuote(tradeId, orderUnitPrice, reqDeliDate, expected)`, `int replyQuote(tradeId, to, expected)`, `int deletePendingQuote(tradeId, expected)` — 모두 `trade_stats='견적요청' and coalesce(adjustCount,0)=:expected` 조건
- 검사 순서: 존재·당사자(404) → 견적·`견적요청`(409) → 차례(403) → `adjustCount` 일치(409) → 횟수(409 `QUOTE_ADJUST_LIMIT`) → 값(400). `adjustCount` 가 낡았고 그 때문에 차례도 아니면 403 이다.

- [ ] **Step 1: 실패하는 테스트** (`QuoteAdjustApiTest`)
  - `turnsAlternateUpToThree`: 판매자→구매자→판매자 200, `adjustCount` 1·2·3, 4번째(구매자) 409 `QUOTE_ADJUST_LIMIT`, 그 뒤 구매자 수락 200.
  - `onlyTurnOwnerActs`: 횟수 0~3 에서 차례 아닌 쪽의 adjust·accept·reject 403, 남은 404.
  - `valueRules`: 단가 0·등록단가+1, 어제 날짜, 둘 다 같음 → 400 과 해당 `fields`. 단가만·날짜만 변경 200.
  - `stalePriceAcceptConflicts`: 낡은 `adjustCount` 로 수락 409, 재고 불변.
  - `concurrentAdjustCountsOnce`: 같은 조정 2개 동시 → 200 1개, `adjust_count` 1.
  - `buyerAcceptReservesStock`: 재고 감소, 부족하면 409 `TRADE_OUT_OF_STOCK`, 성공 후 `/purchase` 200 이고 단가는 마지막 조정 값.
  - `cancelByTurn`: 홀수 차례의 판매자 204, 짝수 차례의 판매자 403, 구매자는 항상 204. 수락·거절 상태 규칙은 그대로.
  - `staleSellerCancelKeepsRow`: `deletePendingQuote(tradeId, 낡은 횟수)` 는 0행.
  - `nullAdjustCountIsZero`: `adjust_count=null` 행은 판매자가 조정할 수 있고 1 이 된다.
  - `QuoteBulkReplyApiTest.buyerTurnIsExcluded`: 홀수 행은 목록·`total` 에서 빠지고 reply 는 건별 `TRADE_NOT_PENDING`.
- [ ] **Step 2:** `./gradlew test --tests "*QuoteAdjustApiTest" --tests "*QuoteBulkReplyApiTest"` → FAIL
- [ ] **Step 3: 구현.** 날짜 검사는 `TradeInputRules.reqDeliDateFailure` 를 쓴다. 구매자 취소도 `견적요청`이면 지금처럼 `deleteIfStatus`, 판매자 취소만 `deletePendingQuote`. `findPendingBySeller`·`countPendingBySeller` 에 짝수 조건을 넣고, `replyGroup` 은 홀수 행을 실패로 돌린다.
- [ ] **Step 4:** `./gradlew test --tests "com.company.market.trade.*"` → PASS
- [ ] **Step 5: 커밋** `feat(backend): 견적 조정 API 와 차례별 수락·거절·취소`

### Task 3: 메일

**Files:** Modify `trade/service/TradeMailEvent.java`, `TradeMailComposer.java`, `TradeMailListener.java`, `TradeService.java`, `QuoteBulkService.java`. Test `TradeMailTest.java`

**Interfaces:**
- Produces: `Kind.QUOTE_ADJUSTED`. `TradeMailEvent` 에 `String reqDeliDate, int adjustCount, Integer prevUnitPrice, String prevReqDeliDate` 추가 (뒤 둘은 조정에서만, 나머지는 null).
- 받는 사람: `QUOTE_ADJUSTED`·`QUOTE_ACCEPTED`·`QUOTE_REJECTED` 는 `actorId` 의 상대.

- [ ] **Step 1: 실패하는 테스트**
  - `adjustMailsOtherSideWithOldAndNew`: 판매자 조정(단가만) → 구매자 1통, 제목 "견적 조정", 본문에 "1,000원 → 950원" 형식, "(조정 1/3)", 날짜에는 "→" 없음, `/my/activity?tab=purchases`. 구매자 조정 → 판매자 1통, `tab=requests`.
  - `buyerReplyMailsSeller`: 구매자 수락·거절 → 판매자 1통, 수락 본문에 "수량을 묶어 뒀어요" 있고 "[구매]하거나" 없음.
  - 견적 요청 본문에 납품희망일과 "수락·조정·거절". 수락·거절·취소 본문은 "견적단가", "희망단가" 없음.
- [ ] **Step 2:** `./gradlew test --tests "*TradeMailTest"` → FAIL
- [ ] **Step 3: 구현.** 문구는 스펙 "메일" 표 그대로. 갱신 쿼리가 영속성 컨텍스트를 비우므로 조정 이벤트는 저장 전에 읽은 값(이전)과 요청 값(새)으로 만든다.
- [ ] **Step 4:** 같은 명령 → PASS
- [ ] **Step 5: 커밋** `feat(backend): 견적 조정 메일, 응답한 쪽의 상대에게 알림`

### Task 4: 화면

**Files:**
- Create: `frontend/src/components/trade/AdjustDialog.tsx`, `lib/validation/quoteAdjust.ts`, `lib/validation/quoteAdjust.test.ts`
- Modify: `types/trade.ts`, `lib/api/trades.ts`, `lib/tradeActions.ts`, `lib/tradeActions.test.ts`, `components/trade/TradeList.tsx`, `messages/trade.ts`, `docs/design.md`, `frontend/e2e/quote.spec.ts`

**Interfaces:**
- Consumes: Task 1 `adjustCount`, Task 2 API.
- Produces: `tradesApi.adjust(tradeId, { orderUnitPrice: number, reqDeliDate: string, adjustCount: number })`, `accept(tradeId, adjustCount)`, `reject(tradeId, adjustCount)`
- Produces: `RowAction` 에 `"adjust"`. `rowActions(item: Pick<Trade,"tradeStats"|"adjustCount">, asBuyer)`
- Produces: `adjustSchema({ listedPrice, quantity, today, currentPrice, currentDate })` — 입력 `{ orderUnitPrice: string, reqDeliDate: string }`

- [ ] **Step 1: 실패하는 테스트**
  - `rowActions` `quoteRequested`: (구매자,0)=`["cancel"]`, (판매자,0)=`["accept","adjust","reject"]`, (구매자,1)=`["accept","adjust","reject","cancel"]`, (판매자,1)=`["cancel"]`, (판매자,2)=`["accept","adjust","reject"]`, (구매자,3)=`["accept","reject","cancel"]`, (판매자,3)=`["cancel"]`. 다른 상태는 기존 기대 그대로.
  - `adjustSchema`: 단가 `""`·`0`·상한+1·소수 실패, 지난 날짜 실패(`reqDeliDate`), 둘 다 같음 실패(`orderUnitPrice`, "단가나 납품희망일을 바꿔 주세요."), 하나만 변경 성공.
- [ ] **Step 2:** `pnpm exec vitest run src/lib/tradeActions.test.ts src/lib/validation/quoteAdjust.test.ts` → FAIL
- [ ] **Step 3: 구현.** `QuoteDialog` 의 폼·오류 표시 방식을 따른다. 창: 지금 값 미리 채움, 남은 횟수 `3 - adjustCount`, 등록단가, 안 바뀌었거나 오류면 [보내기] 비활성, 서버 `fields` 는 해당 칸. 목록: `조정 N/3`(0이면 숨김), `견적요청`에서 내 차례가 아니면 "상대의 응답을 기다리고 있어요". 409·404·403 은 문구를 보이고 다시 읽는다(낡은 화면은 차례가 아니라서 403 이 될 수 있다). 판매자 취소 확인 문구는 기존 견적 취소 문구를 쓴다. 조정 성공 시 줄을 응답 값으로 바꾼다. `trade.errors` 와 견적 요청 창이 새 409 두 개의 서버 문구를 그대로 보이는지 확인한다.
- [ ] **Step 4:** `pnpm typecheck && pnpm lint && pnpm test` → PASS
- [ ] **Step 5: 커밋** `feat(frontend): 견적 조정 버튼과 창`

### Task 5: 문서, 전체 검사, PR

- [ ] **Step 1:** `docs/security.md` "견적" 줄(권한·검증·재요청 제한), `docs/data-model.md`(상태 흐름, `adjust_count` 의미), `docs/decisions.md` 맨 아래 항목과 색인. `TradeStats`·`TradeService` 의 낡은 주석(덮어쓰기, 판매자만 수락)을 고친다.
- [ ] **Step 2:** `./gradlew check`, `pnpm typecheck && pnpm lint && pnpm test` → PASS
- [ ] **Step 3:** `quote.spec.ts` 에 조정 1번과 구매자 수락 흐름을 넣고 `quote.spec.ts`·`quote-bulk.spec.ts` 를 1번 실행 → PASS. 로컬 DB·백엔드를 바꿔야 하면 실행 전에 사용자에게 알린다.
- [ ] **Step 4:** 커밋 `docs: 견적 조정 반영`, 푸시, `dev` 대상 PR. `/code-review` 와 `/security-review` 뒤 타당한 지적 반영, 검사 재실행. 머지는 사용자.
