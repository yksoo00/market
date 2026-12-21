# 견적·구매 겹침 안내와 대기 견적 정리 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 견적이 있는 줄 모르고 직접 구매하는 것을 알려 주고, 재고가 없어진 대기 견적이 말없이 남지 않게 한다.

**Architecture:** 스키마 변경 없음. 직접 구매는 막지 않고 화면에서 확인만 받는다(서버는 읽기 API 하나 추가). "재고 부족"은 저장하지 않고 응답을 만들 때 계산한다. 판매완료로 바뀌는 순간(구매 확정)에만 대기 견적을 거절로 바꾼다.

**Spec:** 별도 설계서 없음 — 아래 "결정"이 설계다. 앞 작업: `2026-12-02-trade-guards.md`.

## 결정 (사용자, 2026-12-03)

| 항목 | 결정 |
|---|---|
| 같은 매물에 대기·수락 견적이 있는데 직접 [구매] | 막지 않고 확인을 한 번 더 받는다. 수락 견적이면 "견적 단가로 구매" 길도 안내. 견적거절은 안내 없음 |
| 대기 견적의 수량 > 남은 재고 (돌아올 수 있음) | 견적 유지, 구매자·판매자 목록에 "재고 부족". 판매자가 수락하면 이유 안내. 재고가 돌아오면 표시가 사라짐 |
| 구매 확정으로 판매완료 (재고가 안 돌아옴) | 대기 견적을 `견적거절`로 바꾸고 구매자에게 "판매 완료로 종료" 메일. 삭제하지 않는다 |
| 수락 견적·구매요청의 만료 | 이번에 안 한다 (기간 미정) |

**기초코드:** 새로 저장하는 정해진 값 없음 (`견적거절`은 기존 값, 메일 종류는 저장하지 않는다).

**감수:** 자동 종료된 견적은 목록·진행 내역에서 판매자가 거절한 것과 같게 보인다(구분하려면 새 상태나 컬럼이 필요). 구분은 메일 문구뿐. 확인 안내는 경고라 API 직접 호출은 막지 않는다.

## Global Constraints

- 문구는 `frontend/src/messages/` 에만. 새 API 는 `bruno/` 파일 같은 PR.
- `docs/decisions.md` 는 feature 브랜치에 넣지 않고 `dev` 에 직접 커밋한다 (CLAUDE.md 2026-12-02).
- 판매자 키는 요청·응답에서 공개용 uid (#198). 새 API 도 같은 변환을 따른다.
- `dev` 에서 worktree 로 작업. 사용자의 작업 트리(`feat/trade-trail-view`, 미커밋 파일)는 건드리지 않는다.
- #200, #201 이 `TradeList.tsx` 를 고치는 중 — 머지된 뒤의 `dev` 에서 시작한다. 먼저 시작해야 하면 충돌 가능성을 PR 본문에 적는다.
- 테스트 통과 판정은 출력의 `BUILD SUCCESSFUL` 줄을 읽어서만. PR 직전에 `./gradlew check` 전체 1번(앞 작업에서 부분 실행만 해 CI 가 깨졌다), 프론트 `pnpm typecheck && pnpm lint && pnpm test`.

## Review Focus

1. 견적 조회가 실패해도 구매는 된다(안내만 없음) — 안내 기능이 구매를 막지 않는다.
2. 남의 견적은 절대 안 나온다 — 조회는 인증 정보의 구매자 것만.
3. 장바구니 줄로 하는 구매·비교·검색 결과에서 연 모달도 같은 안내. 수락 견적에서 연 [구매](`quoteTradeId`)는 안내 없음.
4. 판매완료가 아닌 확정(재고 남음, 다른 묶인 건 있음)은 대기 견적을 건드리지 않는다.
5. 자동 종료와 같은 때 온 구매자의 취소·판매자의 거절 — 상태 조건부 갱신이라 한쪽만 적용되고 메일도 한 번.

---

### Task 1: 직접 구매 전 견적 확인  (브랜치 `feat/purchase-quote-warning`)

**Files:** `TradeController.java`, `TradeService.java`, 새 DTO `trade/dto/MyQuoteResponse.java`, `TradeInfoRepository.java`(필요하면), `bruno/trades/my-quote.bru`, `docs/security.md`, 프론트 `lib/api/trades.ts`, `types/trade.ts`, `components/trade/PurchaseDialog.tsx`, `messages/trade.ts`, 테스트 `TradeApiTest.java`, 새 `lib/quoteWarning.ts` + `lib/quoteWarning.test.ts`

**Interfaces — Produces:**
- `GET /api/v1/trades/my-quote?sellerId=<공개 uid>&regDate=` → `data`: `{ tradeId, tradeStats: "quoteRequested"|"quoteAccepted", orderUnitPrice, orderQuantity }` 또는 `null`. 로그인 필수.
- `quoteWarning(quote: MyQuote | null): { message: string; toQuotePurchase: boolean } | null`

- [ ] **Step 1: 실패하는 테스트.** `TradeApiTest`: 대기 견적이면 그 값이 온다 / 수락 견적이면 `quoteAccepted` / 거절·없음이면 `data` null / 다른 구매자의 견적은 null / 비로그인 401. `quoteWarning.test.ts`: null → null, 대기 → `toQuotePurchase:false`, 수락 → true.
- [ ] **Step 2: 실패 확인.**
- [ ] **Step 3: 구현.** 모달은 직접 구매일 때만(`quoteTradeId` 없음) 매물과 함께 조회. 안내가 있으면 첫 제출은 보내지 않고 모달 안에 안내를 띄우고 버튼을 "그래도 새로 구매"로 바꾼다(모달 위 모달을 쓰지 않는다). 수락 견적이면 내 활동내역(`/my/activity?tab=purchases`) 링크.
- [ ] **Step 4: 통과 확인.** 낮은 칸(3분할 아래, 640×330)에서 안내가 잘리지 않는지.
- [ ] **Step 5: 커밋.** `feat: 견적이 있는 매물을 직접 구매할 때 확인`

### Task 2: 재고 부족 표시  (브랜치 `feat/quote-stock-short`)

**Files:** `trade/dto/TradeResponse.java`, `TradeService.java`(`toResponse` 호출부), `types/trade.ts`, `components/trade/TradeList.tsx`, `QuoteRequestsDialog.tsx`, `messages/trade.ts`, 테스트 `TradeApiTest.java`/`QuoteApiTest.java`

**Interfaces — Produces:** `TradeResponse.stockShort: boolean` — `quoteRequested` 이고 매물의 지금 재고 < 주문 수량일 때만 true. 저장하지 않는다.

- [ ] **Step 1: 실패하는 테스트.** 재고 3·견적 10 → true (구매자·판매자 목록 둘 다) / 재고가 돌아오면 false / 재고 = 수량이면 false / 수락·구매요청 상태는 false.
- [ ] **Step 2: 실패 확인.**
- [ ] **Step 3: 구현.** 목록은 이미 읽는 매물 스냅샷의 재고를 쓴다(추가 조회 없음). 두 목록 줄에 "재고 부족" 표시. 부족한 줄의 [수락]이 `TRADE_OUT_OF_STOCK` 이면 판매자용 문구: "남은 재고가 견적 수량보다 적어 수락할 수 없어요. 묶인 수량이 풀리면 다시 수락할 수 있어요."
- [ ] **Step 4: 통과 확인.** 390px 와 분할 화면에서 표시 확인.
- [ ] **Step 5: 커밋.** `feat: 재고가 모자란 대기 견적에 재고 부족 표시`

### Task 3: 판매완료 때 대기 견적 종료  (Task 2 와 같은 브랜치)

**Files:** `ListingService.markSoldOutIfEmpty`(void → boolean), `TradeService.complete`, `TradeInfoRepository.java`, `TradeMailEvent.Kind`, `TradeMailComposer.java`, `TradeMailListener.java`, `docs/security.md`, 테스트 `TradeApiTest.java`, `TradeMailTest.java`

**Interfaces — Produces:** `boolean markSoldOutIfEmpty(ListingId)` — 이번 호출이 판매완료로 만들었으면 true. `Kind.QUOTE_CLOSED_SOLD_OUT` → 구매자에게만.

- [ ] **Step 1: 실패하는 테스트.** 마지막 재고 확정 → 그 매물의 대기 견적 전부 `견적거절` + 이력 거절 줄 + 구매자마다 메일 1통(제목에 "판매 완료") / 재고가 남은 확정 → 그대로 / 다른 묶인 건이 있는 확정 → 그대로 / 다른 매물의 견적 → 그대로.
- [ ] **Step 2: 실패 확인.**
- [ ] **Step 3: 구현.** `complete` 에서 true 일 때만, 이미 잠근 매물 안에서 대기 견적을 읽어 건별로 `updateStatus(tradeId, QUOTE_REQUESTED, QUOTE_REJECTED)` 가 1일 때만 이력·메일. 메일 문구: "매물이 판매 완료되어 견적이 종료됐어요. 판매자가 거절한 것이 아니에요."
- [ ] **Step 4: 통과 확인.** `./gradlew check` 전체.
- [ ] **Step 5: 커밋.** `feat: 판매완료되면 대기 견적을 종료하고 알림`

## 마무리

- [ ] PR 2개(대상 `dev`), PR 마다 `/code-review` 1번. 권한 검사가 있는 새 읽기 API 가 있으니 Task 1 PR 은 `/security-review` 도.
- [ ] `docs/decisions.md` 항목 1개를 `dev` 에 직접 커밋.
- [ ] E2E: 구매·견적 spec 을 PR 직전에 1번. 못 돌리면 PR 본문과 보고에 적는다.
