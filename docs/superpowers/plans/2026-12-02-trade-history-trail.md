# 거래 과정 이력 쌓기 구현 계획

> **For agentic workers:** REQUIRED SUB-SKILL: superpowers:executing-plans (직접 구현). 단계는 체크박스(`- [ ]`)로 추적.

**Goal:** 거래 상태가 바뀔 때마다 `trd_trade_history` 에 한 줄을 쌓고 `trd_trade_info.trade_date` 를 갱신한다. 거래내역 화면은 `구매확정`만 보이게 하고, 취소한 거래ID 를 다시 쓰지 않게 한다.

**Architecture:** 이력 쌓기는 `trade/service/TradeHistoryRecorder` 한 곳이 맡는다. `TradeService` 와 `TradeListingCleanup` 의 상태 변경 지점이 거래정보를 고친 같은 트랜잭션 안에서 이 기록기를 부른다. 스키마 변경은 없다(칸은 PR #188 에서 추가).

**Tech Stack:** Spring Boot, JPA, JdbcTemplate, PostgreSQL 16.

## 설계

사용자 결정 2026-12-02 (상무님과 논의): 거래정보는 한 행으로 현재 상태를 덮어쓰고, 지나온 과정은 거래이력에 한 줄씩 쌓는다. 취소는 거래정보 행을 지우고(지금처럼) 이력에 `취소` 한 줄을 남긴다(사용자 확인, 취소자는 남기지 않음).

### 이력에 남기는 때

| 지점 (`TradeService`) | 거래정보 | 쌓는 거래상태 |
|---|---|---|
| `request` 직접 구매 | 새 행 | `구매요청` |
| `request` 장바구니에서 구매 | 장바구니 행이 구매요청으로 | `구매요청` |
| 견적 요청 (새 행·장바구니에서·재요청 덮어쓰기) | `견적요청` | `견적요청` |
| `reply` 수락·거절 (단건) | `견적수락`·`견적거절` | `견적수락`·`견적거절` |
| `QuoteBulkService.replyGroup` 일괄 수락·거절 (단건과 규칙을 따로 구현한 경로 — 구현하며 찾음) | `견적수락`·`견적거절` | `견적수락`·`견적거절` |
| `purchaseFromQuote` | 수락된 행이 `구매요청`으로 | `구매요청` |
| `complete` | `구매확정` | `구매확정` (지금 쌓는 줄) |
| `cancel` (견적요청·견적거절·견적수락·구매요청) | 행 삭제 | `취소` |
| `TradeListingCleanup` 매물 삭제 때 지워지는 견적요청·견적거절 행 | 행 삭제 | `취소` (내가 정한 것: 취소와 같은 취급) |

남기지 않는 것: 장바구니·비교(`구매검토`)의 담기·빼기·만료. 조정은 기능이 아직 없어 이번에 없다(나중에 같은 기록기를 부르면 된다).

### 이력 한 줄의 값

| 칸 | 값 |
|---|---|
| `user_id`, `trade_id` | 거래정보와 같음 (`user_id` 는 구매자) |
| `trade_date` | 그 줄이 쌓인 시각 (UTC `yyyyMMddHHmmss`). 거래정보 `trade_date` 와 같은 값 |
| `prod_id`, `seller_id`, `req_deli_date` | 거래정보 행에서 |
| `trade_type` | 거래정보의 거래종류 (`견적조정`·`거래`). 지금은 구매확정 줄에 항상 `거래`를 썼다 — 견적에서 온 확정도 `견적조정` 이 된다 |
| `trade_unit_price`, `trade_quantity`, `trade_amount` | 주문단가·주문량·단가×수량 (요청 때 int 범위를 넘는 금액은 이미 거절한다) |
| `trade_stats` | 위 표의 거래상태 |
| `adjust_count` | 0 (조정 기능이 생길 때 거래정보 값을 쓴다) |

### 거래일시 갱신
- 위 표의 모든 지점에서 이력에 쌓은 시각과 같은 값으로 거래정보 `trade_date` 를 쓴다(취소는 행이 없어 이력만).
- `reg_date` 는 바꾸지 않는다. 견적요청의 48·72시간 계산(관리자 기능, 다음 작업)은 `trade_date` 로 한다.
- `trade_date` 는 엔티티에 매핑하지 않고 `JdbcTemplate` 으로 쓴다. 엔티티에 두면 나중에 오래된 영속 엔티티가 flush 될 때 값을 되돌릴 수 있다.

### 같은 초 충돌
이력 PK 가 `(user_id, trade_id, trade_date)` 라 같은 거래가 같은 초에 두 번 바뀌면 겹친다. 테스트는 시계를 고정해서 실제로 겹친다. 기록기가 쌓기 전에 PK 를 확인하고 이미 있으면 1초씩 늦춘다(그 줄과 거래정보 `trade_date` 모두 늦춘 값). 시각이 최대 몇 초 어긋날 수 있지만 줄 순서는 항상 맞는다.

### 거래ID 재사용 방지
`TradeIdGenerator` 가 순번을 "거래정보의 그 시간대 최댓값 + 1" 로 만든다. 취소로 행이 지워지면 같은 번호가 다시 나온다. 거래정보와 거래이력 두 곳의 최댓값 중 큰 쪽에 1을 더한다 (`TradeHistoryRepository.findMaxTradeIdBetween` 추가).

### 거래내역 화면
`TradeHistoryRepository` 의 `findPage`·`findKeys`·`findProdIds` 에 `거래상태가 비었거나 구매확정` 조건을 건다. 비어 있는 줄(PR #188 이전에 쌓였거나, 롤링 배포 중 옛 버전이 쌓은 줄)은 구매확정이다.

### 영향 검토
- API·화면: 응답 모양은 안 바뀐다. 거래내역은 같은 건만 보인다.
- 거래정보: `trade_date` 만 늘어난다. 목록·정렬은 `reg_date` 를 그대로 쓴다.
- 성능: 상태 변경마다 insert 1건 + update 1건이 는다. 같은 초 확인용 PK 조회 1건.
- 기존 진행 중 거래는 이력 줄이 없다(`trade_date` = `reg_date` 로 채워 둠). 이후 변경부터 쌓인다.
- 메일·재고·락 순서는 건드리지 않는다. 기록은 상태를 바꾼 뒤, 메일 이벤트 발행 전에 부른다.

## Global Constraints

- 시작 조건: PR #188 이 `dev` 에 머지된 뒤 `dev` 에서 `feat/trade-history-trail` 을 만든다.
- 새 테이블·컬럼·라이브러리 없음. 스키마 변경이 필요해지면 멈추고 묻는다.
- 한글 파일은 필요한 줄만 국소 수정한다(BOM 없는 UTF-8). 문구는 `frontend/src/messages/` 규칙을 따르되 이번엔 화면 문구가 없다.
- `./gradlew test --tests` 로 바꾼 영역만 돌리고, 끝에 `./gradlew check` 1번.

## Review Focus

- 상태를 바꾸는 지점이 위 표에서 빠지지 않았는지 (특히 일괄 견적 등록 경로가 `TradeService` 의 같은 메서드를 타는지).
- 기록과 거래정보 수정이 한 트랜잭션이라 중간에 실패하면 둘 다 롤백되는지.
- `reply`·`cancel` 처럼 JPQL 벌크 수정 뒤(영속성 컨텍스트가 비워짐)에도 기록기가 쓰는 값이 맞는지.
- 같은 초 충돌 처리가 순서를 지키는지.
- 거래내역에 취소·견적 줄이 새어 나오지 않는지.

---

### 작업 1: 기록기와 거래ID

**Files:**
- Modify: `trade/domain/TradeHistory.java` (칸 `tradeStats`·`adjustCount`·`reqDeliDate`, 빌더)
- Create: `trade/service/TradeHistoryRecorder.java`
- Modify: `trade/repository/TradeHistoryRepository.java` (`findMaxTradeIdBetween`), `trade/service/TradeIdGenerator.java`
- Test: `trade/service/TradeHistoryRecorderTest.java` (신규), 거래ID 테스트

**Produces:** `TradeHistoryRecorder.record(TradeInfo trade, String tradeStats)` — 이력 한 줄 + 거래정보 `trade_date`. 취소는 `recordCanceled(TradeInfo trade)` (거래정보 갱신 없음).

- [ ] **1.** 실패하는 테스트를 쓴다: 한 줄 저장(값 매핑), 같은 초 두 번이면 두 번째는 1초 뒤, 거래정보 `trade_date` 가 쌓은 시각과 같음, 취소 줄, 취소 뒤 같은 시간대 새 거래ID 가 이어서 증가.
- [ ] **2.** `./gradlew test --tests "*TradeHistoryRecorderTest" --tests "*TradeId*"` 실행. FAIL 확인.
- [ ] **3.** 구현한다.
- [ ] **4.** 같은 명령 PASS 확인.
- [ ] **5.** 커밋: `feat(backend): 거래 이력 기록기와 거래ID 재사용 방지`

### 작업 2: 상태 변경 지점 연결

**Files:**
- Modify: `trade/service/TradeService.java` (`request`, 견적 요청 메서드, `complete`, `cancel`, `purchaseFromQuote`, `reply`), `trade/service/TradeListingCleanup.java`, `trade/repository/TradeInfoRepository.java` (지워질 행 조회)
- Test: `TradeApiTest.java`, `QuoteApiTest.java`, `QuoteBulkReplyApiTest.java`, `TradeActivityApiTest.java`

- [ ] **1.** 테스트를 먼저 바꾼다. 흐름별로 이력 줄 순서와 `trade_stats` 를 확인한다.
  - 직접 구매 → 구매확정: `구매요청`, `구매확정`
  - 견적요청 → 수락 → [구매] → 구매확정: `견적요청`, `견적수락`, `구매요청`, `구매확정` (`trade_type` 은 `견적조정`)
  - 견적요청 → 거절 → 재요청: `견적요청`, `견적거절`, `견적요청`
  - 각 단계에서 취소: 마지막 줄이 `취소`, 거래정보 행 없음
  - 매물 삭제로 지워지는 견적요청·견적거절: `취소`
  - 장바구니·비교 담기·빼기: 이력 줄 없음
  - 기존 테스트 중 취소 뒤 이력 0건을 기대하던 단언(`historyCount().isZero()`)은 `취소` 줄 기준으로 고친다.
- [ ] **2.** `./gradlew test --tests "*TradeApiTest" --tests "*QuoteApiTest" --tests "*QuoteBulkReplyApiTest" --tests "*TradeActivityApiTest"` 실행. FAIL 확인.
- [ ] **3.** 지점마다 기록기를 부른다. 구매확정의 기존 `histories.save(...)` 는 기록기로 바꾼다.
- [ ] **4.** 같은 명령 PASS 확인.
- [ ] **5.** 커밋: `feat(backend): 거래 상태가 바뀔 때마다 이력을 쌓는다`

### 작업 3: 거래내역은 구매확정만

**Files:**
- Modify: `trade/repository/TradeHistoryRepository.java` (`findPage`·`findKeys`·`findProdIds`)
- Test: `TradeActivityApiTest.java`

- [ ] **1.** 테스트를 먼저 쓴다: 견적요청·구매요청·취소 줄이 있는 거래는 이력 화면에 안 나오고, `trade_stats` 가 비어 있는 줄과 `구매확정` 줄만 나온다(검색어·금액 필터·페이지 번호 총건수 포함).
- [ ] **2.** 실행해서 FAIL 확인 → 조건을 건다 → PASS 확인.
- [ ] **3.** 커밋: `fix(backend): 거래내역은 구매확정만 보인다`

### 작업 4: 문서와 PR

- [ ] **1.** `docs/data-model.md` 거래이력 설명("구매확정만 1줄, 취소는 쌓지 않는다")과 거래정보 `trade_date` 설명("채우는 코드는 아직 없다"), `TradeHistory.java`·`TradeService.cancel` 주석의 "이력에 안 쌓는다"를 고친다.
- [ ] **2.** `docs/decisions.md` 아래에 2026-12-02 항목을 덧붙인다(취소도 이력에 남김, 거래정보 행 삭제는 유지, 거래ID 재사용 방지, 같은 초 1초 밀기).
- [ ] **3.** `./gradlew check` 와 해당 흐름 E2E spec 1번(구매·견적).
- [ ] **4.** 커밋, 푸시, `dev` 대상 PR 생성. `/code-review` 1번. 머지는 사용자가 한다.
