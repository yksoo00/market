# 견적 조정 금액 범위 제한과 바뀐 내용 표시 구현 계획

> **For agentic workers:** REQUIRED SUB-SKILL: superpowers:executing-plans (직접 구현). 단계는 체크박스(`- [ ]`)로 추적.

**Goal:** 견적 조정에서 새 단가를 "내 직전 제안과 상대 직전 제안 사이(양 끝 제외)"로 제한하고, 목록·조정창에 직전 제안 대비 바뀐 값을 보인다.

**Architecture:** 지난 제안은 거래이력(`견적요청` 줄, 조정회수별)에 있다(PR #189·#186). 서버가 그 줄로 범위를 계산해 조정을 검증하고, 같은 값을 `TradeResponse` 로 내려 프론트가 안내·검증·표시에 쓴다. 거래정보에 칸을 더하지 않는다.

**Tech Stack:** Spring Boot, JPA, Next.js, zod, Vitest.

## 설계

사용자 결정 2026-12-02: 금액 범위 제한과 바뀐 내용 표시를 둘 다 한다. 범위는 **양 끝 제외**.

### 범위 규칙
견적 조정의 현재 조정회수를 n 이라 하면(짝수면 판매자, 홀수면 구매자 차례, 3 이면 수락·거절만):

| 항목 | 값 |
|---|---|
| 상대 직전 제안 | 거래정보의 지금 단가(`order_unit_price`) — 방금 상대가 낸 값 |
| 내 직전 제안 | n = 0(판매자 첫 조정): 요청 때 복사한 등록단가(`sales_unit_price`). n ≥ 1: 이력에서 `trade_stats = '견적요청'` 이고 `adjust_count = n-1` 인 **가장 최근** 줄의 `trade_unit_price` |
| 허용 범위 | 두 값 사이, **양 끝 제외** (작은 값 < 새 단가 < 큰 값) |

예) 등록단가 1,000, 구매자 요청 800: 판매자 첫 조정은 801~999. 판매자가 900을 내면 구매자는 800 초과 900 미만(801~899).

내가 정한 것 (승인 때 확인):
- **날짜만 조정**(새 단가 = 지금 단가)은 범위 검사 없이 허용한다. 지금도 "단가만·날짜만 바꾸는 건 된다" 이고, 상대 직전 제안은 범위의 끝이라 그대로 두면 끝 제외 규칙에 걸리기 때문이다. 단가와 날짜가 모두 그대로면 지금처럼 400.
- 범위 안에 정수가 없으면(예: 800과 801) 단가는 못 바꾸고 날짜만 조정할 수 있다. 화면은 그 사정을 안내한다.
- **이력에 내 직전 제안 줄이 없으면**(이력 도입 전부터 진행 중이던 협상) 그쪽 끝만 기존 규칙(단가 1 이상 / 등록단가 이하)으로 푼다. 상대 쪽 끝(지금 단가)은 항상 적용한다.
- 납품희망일은 범위 제한이 없다(기존 규칙 그대로).
- 기존 규칙(단가 ≤ 등록단가, 금액 int 범위)은 그대로 먼저 적용한다.

### 바뀐 내용 표시
- 조정회수 n ≥ 1 인 견적은 직전 상태(`adjust_count = n-1` 인 가장 최근 `견적요청` 줄)의 단가·납품희망일과 지금 값이 다르면 그 차이를 보인다. n = 0 이면 비교할 것이 없어 안 보인다.
- 서버가 `TradeResponse` 에 내려 준다. 새 필드: `previousUnitPrice`(Integer), `previousReqDeliDate`(String yyyyMMdd) — 직전 줄이 없거나 n = 0 이면 null. 범위 안내용 `adjustLow`·`adjustHigh`(Integer, 양 끝 제외 경계, 허용 범위를 모르면 null).
- 프론트: 목록(`TradeList`)에서 단가·납품희망일 옆에 작은 회색 글씨로 `이전 1,000원`·`이전 20991130`(목록의 현재 값과 같은 형식). 받은 견적요청 한꺼번에 처리 창(`QuoteRequestsDialog`)은 별도 응답(`QuoteRequestListResponse`)이라 이번에 제외한다(구현하며 정함, 감수로 decisions.md 에 적음). 조정창은 "N원 초과 M원 미만으로 입력" 안내와 같은 규칙의 입력 검사.

### 영향 검토
- API: `TradeResponse` 필드 추가(기존 소비자는 무시). `POST /trades/{id}/adjust` 가 범위 밖 단가를 400(`fields.orderUnitPrice`)으로 거절한다 — 새 거절 사유.
- 목록 조회: 견적 N건의 직전 줄을 한 번에 읽는다(건마다 조회 금지). 이력 `trade_id` 인덱스는 PK 뒤쪽이라 줄 수가 많아지면 `ix_trd_trade_history_*` 추가를 검토하되 이번엔 하지 않는다.
- 일괄 [모두 수락]·수락·거절 규칙은 바뀌지 않는다. 구매 흐름 영향 없음. 스키마 변경 없음.

## Global Constraints

- 시작 조건: PR #186 이 머지된 뒤 `dev` 에서 `feat/quote-adjust-range` 를 만든다. 머지 전에는 #186 브랜치 위에서 만들고 머지 후 `dev` 대상으로 올린다.
- 새 테이블·컬럼·라이브러리 없음. 정의서·마이그레이션 변경 없음.
- 사용자에게 보이는 문구는 `frontend/src/messages/trade.ts` 에만 둔다.
- 입력 검증은 두 층(서버 Bean/서비스 검증, 프론트 zod) 모두. 같은 규칙·같은 문구 수치.
- 한글 파일은 필요한 줄만 국소 수정(BOM 없는 UTF-8).
- 테스트는 바꾼 영역만, 끝에 `./gradlew check` 1번과 `pnpm typecheck && pnpm lint && pnpm test`.

## Review Focus

- 범위 양 끝 값 자체(801 아래, 999 위)가 거절되고 경계 안쪽이 통과한다. → 작업 1
- 날짜만 조정(단가 그대로)은 범위와 무관하게 통과한다. → 작업 1
- 재요청으로 협상이 다시 시작된 뒤 이전 협상의 줄이 범위에 섞이지 않는다(가장 최근 줄만). → 작업 1
- 이력이 없는 진행 중 협상은 상대 쪽 끝만 적용해 조정이 막히지 않는다. → 작업 1
- 직전 줄이 없는 n = 0, 이력 없는 견적은 `previous*`·`adjust*` 가 null 이고 화면이 깨지지 않는다. → 작업 2·3
- 범위에 정수가 없을 때 화면이 막다른 길이 아니라 날짜만 조정하도록 안내한다. → 작업 3

---

### 작업 1: 서버 범위 검증

**Files:**
- Create: `backend/src/main/java/com/company/market/trade/service/QuoteRange.java`
- Modify: `trade/repository/TradeHistoryRepository.java`, `trade/service/TradeService.java`(`adjust`), `common/exception/ErrorCode.java`(필요하면)
- Test: `trade/service/QuoteRangeTest.java`(신규, 순수 단위), `trade/controller/QuoteAdjustApiTest.java`

**Interfaces:**
- Produces: `record QuoteRange(Integer low, Integer high)` — 양 끝 제외 경계. `static QuoteRange of(Integer ownPrevious, int counterpartLast)`: 두 값 중 작은 쪽이 `low`, 큰 쪽이 `high`; `ownPrevious` 가 null 이면 상대 쪽 끝만으로 푼다(상대가 등록단가보다 낮으면 `high` 는 null 이고 기존 상한은 호출자가 적용). `boolean contains(int price)`, `boolean isEmpty()`(사이에 정수가 없음).
- Produces: `TradeHistoryRepository.findLatestQuoteLine(String tradeId, int adjustCount): Optional<TradeHistory>` — `trade_stats = '견적요청'` 이고 해당 `adjust_count` 인 가장 최근(`trade_date` 내림차순 첫 줄).
- `TradeService.adjust`: 기존 검증 뒤에 새 단가가 지금 단가와 다르면 `QuoteRange` 로 검사해 어긋나면 `ValidationException` `orderUnitPrice` 문구 `단가는 {low}원 초과 {high}원 미만으로 입력해 주세요.`. 범위가 비면 `이 구간에는 입력할 수 있는 단가가 없어요. 납품희망일만 바꿔 주세요.`

- [ ] **Step 1: 실패하는 테스트를 쓴다.**
  - `QuoteRangeTest`: `of(1000, 800)` → low 800, high 1000, `contains(801)`·`contains(999)` 참, `contains(800)`·`contains(1000)` 거짓. `of(800, 900)`(구매자 쪽) → 800~900 양 끝 제외. `of(800, 801).isEmpty()` 참. `of(null, 800)` → low 800, high null.
  - `QuoteAdjustApiTest`: 요청 800/등록 1000 → 판매자 조정 `800` 400, `1000` 400, `801` 통과, `999` 통과 따로. 판매자가 900 을 낸 뒤 구매자 조정 `900`·`800` 400, `850` 통과. 날짜만 조정(단가 그대로)은 범위 밖이어도 200. 재요청 뒤 새 협상은 새 줄 기준(이전 협상의 줄이 섞이지 않음). 이력 줄을 지운 진행 중 견적은 상대 쪽 끝(지금 단가)만 적용되어 조정된다.
- [ ] **Step 2:** `./gradlew test --tests "*QuoteRangeTest" --tests "*QuoteAdjustApiTest"` 실행. FAIL 확인.
- [ ] **Step 3:** 구현한다. `adjust` 는 `quoteOnMyTurn` 직후 n 을 알고, n ≥ 1 이면 `findLatestQuoteLine(tradeId, n-1)` 로 내 직전 제안을, n = 0 이면 `trade.getSalesUnitPrice()` 를 쓴다.
- [ ] **Step 4:** 같은 명령 PASS 확인.
- [ ] **Step 5:** 커밋 `feat(backend): 견적 조정 금액은 양 끝을 뺀 직전 제안 사이로`

### 작업 2: 응답에 이전 값과 범위

**Files:**
- Modify: `trade/dto/TradeResponse.java`, `trade/service/TradeService.java`(`toResponse`·목록·`respond` 경로), `trade/repository/TradeHistoryRepository.java`
- Test: `QuoteAdjustApiTest.java`, `TradeApiTest.java`(응답 모양)

**Interfaces:**
- Consumes: 작업 1 의 `QuoteRange`, `findLatestQuoteLine`.
- Produces: `TradeResponse` 끝에 `Integer previousUnitPrice, String previousReqDeliDate, Integer adjustLow, Integer adjustHigh` 추가. 목록용 일괄 조회 `TradeHistoryRepository.findQuoteLines(Collection<String> tradeIds): List<TradeHistory>`(해당 거래들의 `견적요청` 줄 전부) — 서비스가 거래마다 `adjust_count = n-1` 인 가장 최근 줄을 고른다.

- [ ] **Step 1: 실패하는 테스트를 쓴다.** 조정 1번 뒤 응답의 `previousUnitPrice`·`previousReqDeliDate` 가 직전 값, n = 0 견적과 구매요청은 null. 판매자 차례(n 짝수)·구매자 차례(n 홀수)에 `adjustLow`·`adjustHigh` 가 위 규칙대로이고, n = 3 이면 null. 목록 응답에서도 같다(견적 3건이어도 이력 조회는 한 번 — 쿼리 수를 세는 테스트는 만들지 않고 코드 구조로 보장).
- [ ] **Step 2:** `./gradlew test --tests "*QuoteAdjustApiTest" --tests "*TradeApiTest"` 실행. FAIL 확인.
- [ ] **Step 3:** 구현한다. 새 필드는 견적(`QUOTE`)의 진행 중 줄에만 채운다.
- [ ] **Step 4:** 같은 명령 PASS 확인.
- [ ] **Step 5:** 커밋 `feat(backend): 거래 응답에 직전 제안과 조정 범위를 담는다`

### 작업 3: 프론트 표시와 검증

**Files:**
- Modify: `frontend/src/types/trade.ts`, `frontend/src/lib/validation/quoteAdjust.ts`, `frontend/src/components/trade/AdjustDialog.tsx`, `frontend/src/components/trade/TradeList.tsx`, `frontend/src/messages/trade.ts`
- Test: `frontend/src/lib/validation/quoteAdjust.test.ts`, 표시용 순수 함수 테스트(`lib/tradeActions.test.ts` 또는 새 `lib/quoteDiff.test.ts`)

**Interfaces:**
- Consumes: 작업 2 의 `previousUnitPrice`, `previousReqDeliDate`, `adjustLow`, `adjustHigh`.
- Produces: `AdjustLimits` 에 `low: number | null`, `high: number | null` 추가(양 끝 제외). `adjustSchema` 는 단가가 `currentPrice` 와 다를 때만 `low < n < high` 를 검사(문구는 서버와 같게 `trade.adjust.validation.range(low, high)`), 같으면 범위 검사 생략. `lib/quoteDiff.ts` 의 `quoteChanges(trade): { price: number | null; date: string | null }` — 지금 값과 직전 값이 다른 항목만(없으면 null).

- [ ] **Step 1: 실패하는 테스트를 쓴다.** `adjustSchema`: low 800/high 1000 에서 `800`·`1000` 거절, `801`·`999` 통과, 단가가 지금 값과 같으면(날짜만 바꿈) 범위 밖이어도 통과, low/high 가 null 이면 기존 규칙만. 범위가 비는 경우(`low+1 === high`)의 안내 문구 키. `quoteChanges`: 직전 값이 없으면 둘 다 null, 단가만 달라졌으면 price 만 채움.
- [ ] **Step 2:** `pnpm exec vitest run src/lib/validation/quoteAdjust.test.ts src/lib/quoteDiff.test.ts` 실행. FAIL 확인.
- [ ] **Step 3:** 구현한다. 목록은 단가·납품희망일 옆에 `이전 …` 회색 작은 글씨, 조정창은 입력 위에 허용 범위 안내와 범위가 비었을 때의 "날짜만 바꿔 주세요" 안내. 모양은 `docs/design.md`.
- [ ] **Step 4:** 같은 명령과 `pnpm typecheck && pnpm lint && pnpm test` PASS 확인.
- [ ] **Step 5:** 커밋 `feat(frontend): 견적 조정 범위 안내와 바뀐 값 표시`

### 작업 4: 문서와 PR

- [ ] **Step 1:** `docs/security.md` 입력 검증의 견적 조정 규칙에 범위(양 끝 제외, 날짜만 조정 예외)를 추가한다. `docs/decisions.md` 에 2026-12-02 항목(범위 양 끝 제외·날짜만 조정 예외·이력 기반, 이유와 감수: 이력 도입 전 협상은 한쪽 끝만 적용)을 덧붙이고 견적 조정 항목의 "하지 않은 것(금액 범위 제한·바뀐 값 표시)"을 대체 표시한다. 견적 조정 스펙의 같은 문구도 맞춘다.
- [ ] **Step 2:** `./gradlew check` 와 프론트 검사. 견적 E2E(`quote.spec.ts`)를 1번 돌린다(조정 흐름이 범위 안에서 통과하는지 — 범위 밖 값을 쓰는 단계가 있으면 spec 을 고친다).
- [ ] **Step 3:** 푸시, `dev` 대상 PR(본문: 무엇을·왜·확인 방법). `/code-review` 1번, `/security-review`(입력 검증 변경 포함). 머지는 사용자가 한다.
