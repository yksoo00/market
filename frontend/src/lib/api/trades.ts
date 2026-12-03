import { api } from "@/lib/api/client";
import type { FilterValues } from "@/lib/detailFilter";
import { tradeApiParams } from "@/lib/tradeFilter";
import { historyApiParams } from "@/lib/historyFilter";
import type { HeldQuantities, MyQuote, HistorySide, CanceledTradePage, PendingCounts, QuoteItem, QuoteReplyResult, QuoteRequestList, Trade, TradeCreateRequest, TradeHistoryPage, TradePage, TradeRole, TradeScopes, TradeStats, TradeTrailLine } from "@/types/trade";

const action = (tradeId: string, what: "complete" | "accept" | "reject" | "adjust", body?: object) =>
  api<Trade>(`/api/v1/trades/${encodeURIComponent(tradeId)}/${what}`, { method: "POST", ...(body ? { body: JSON.stringify(body) } : {}) });

/** 수락·거절 때 보내는, 화면에서 본 견적 값 */
type SeenQuote = { adjustCount: number; orderUnitPrice: number; orderQuantity: number; reqDeliDate: string | null };

const seenBody = ({ adjustCount, orderUnitPrice, orderQuantity, reqDeliDate }: SeenQuote) => ({ adjustCount, orderUnitPrice, orderQuantity, reqDeliDate });

export const tradesApi = {
  /** idempotencyKey: 모달을 연 동안 같은 값. 응답이 유실돼 다시 눌러도 재고가 두 번 줄지 않게 (security.md "중복 생성 방지") */
  create: (req: TradeCreateRequest, idempotencyKey: string) =>
    api<Trade>("/api/v1/trades", { method: "POST", body: JSON.stringify(req), headers: { "Idempotency-Key": idempotencyKey } }),
  /** 견적 요청 1~20개. 하나라도 틀리면 아무것도 안 생긴다. 키는 create 와 같은 이유 */
  createQuotes: (items: QuoteItem[], idempotencyKey: string) =>
    api<Trade[]>("/api/v1/trades/quotes", {
      method: "POST",
      body: JSON.stringify({ items }),
      headers: { "Idempotency-Key": idempotencyKey },
    }),
  /** 수락된 견적에서 [구매] — 같은 거래가 구매요청이 된다 (새 거래 없음). 단가는 서버가 지금 매물 단가로 정한다 */
  purchaseQuote: (tradeId: string, body: { orderQuantity: number; reqDeliDate: string; remarks?: string }) =>
    api<Trade>(`/api/v1/trades/${encodeURIComponent(tradeId)}/purchase`, { method: "POST", body: JSON.stringify(body) }),
  /** 구매자 거래완료 → 구매확정 */
  complete: (tradeId: string) => action(tradeId, "complete"),
  /** 차례인 사람의 견적 수락·거절. adjustCount 는 화면에서 본 값 — 그사이 바뀌었으면 409 */
  accept: (tradeId: string, seen: SeenQuote) => action(tradeId, "accept", seenBody(seen)),
  reject: (tradeId: string, seen: SeenQuote) => action(tradeId, "reject", seenBody(seen)),
  /** 차례인 사람의 견적 조정 (합쳐서 3번) */
  adjust: (tradeId: string, body: { orderUnitPrice: number; reqDeliDate: string; adjustCount: number }) => action(tradeId, "adjust", body),
  /** 내가 받은 견적요청 전부 (오래된 순 30건 + 전체 건수) — 한꺼번에 처리 모달 */
  quoteRequests: () => api<QuoteRequestList>("/api/v1/trades/quote-requests", { cache: "no-store" }),
  /** 받은 견적요청 1~30건을 한꺼번에 수락·거절 — 건별 결과. 같은 매물 묶음은 수락 합계가 재고를 넘으면 통째로 실패 */
  replyQuotes: (tradeIds: string[], decision: "accept" | "reject") =>
    api<{ results: QuoteReplyResult[] }>("/api/v1/trades/quote-requests/reply", { method: "POST", body: JSON.stringify({ tradeIds, decision }) }),
  /** 취소 = 행 삭제 → 204 (돌려줄 거래 없음) */
  /** seen: 화면에서 본 상태·조정 횟수 — 그사이 바뀌었으면(수락 등) 409 */
  cancel: (tradeId: string, seen: { tradeStats: TradeStats; adjustCount: number }) =>
    api<null>(`/api/v1/trades/${encodeURIComponent(tradeId)}/cancel`, {
      method: "POST",
      body: JSON.stringify({ tradeStats: seen.tradeStats, adjustCount: seen.adjustCount }),
    }),
  /** filter: 검색어·상태·기간·금액·정렬 (빈 값은 안 보낸다). active: 내 활동내역 — 진행 중 거래만 (구매자 견적요청·견적수락·견적거절·구매요청, 판매자 견적요청·구매요청) */
  list: (role: TradeRole, opts: { reg?: string; page?: number; active?: boolean; filter?: FilterValues } = {}) => {
    const q = new URLSearchParams({ role, page: String(opts.page ?? 1) });
    for (const [k, v] of tradeApiParams(opts.filter ?? {})) q.set(k, v);
    if (opts.reg) q.set("reg", opts.reg);
    if (opts.active) q.set("active", "true");
    return api<TradePage>(`/api/v1/trades?${q}`, { cache: "no-store" });
  },
  /** 직접 구매 전에 "이 매물에 내 견적이 있나" */
  myQuote: (sellerId: string, regDate: string) =>
    api<MyQuote | null>(`/api/v1/trades/my-quote?${new URLSearchParams({ sellerId, regDate })}`, { cache: "no-store" }),
  /** 한 거래의 진행 내역 (오래된 순) */
  trail: (tradeId: string) => api<TradeTrailLine[]>(`/api/v1/trades/${encodeURIComponent(tradeId)}/trail`, { cache: "no-store" }),
  /** 취소된 거래 (최신순 20건) */
  canceled: (page: number) => api<CanceledTradePage>(`/api/v1/trades/canceled?page=${page}`, { cache: "no-store" }),
  pendingCounts: () => api<PendingCounts>("/api/v1/trades/pending-counts", { cache: "no-store" }),
  /** 내 판매글 표의 재고 옆 "묶임 N" */
  heldQuantities: () => api<HeldQuantities>("/api/v1/trades/held-quantities", { cache: "no-store" }),
  /** 내 거래이력(구매확정만), 페이지 번호 방식 */
  history: (side: HistorySide, page = 1, filter: FilterValues = {}) => {
    const q = new URLSearchParams({ side, page: String(page) });
    for (const [k, v] of historyApiParams(filter)) q.set(k, v);
    return api<TradeHistoryPage>(`/api/v1/trades/history?${q}`, { cache: "no-store" });
  },
  /** 검색 범위 탭 판정. 비로그인이면 401 — 호출하는 쪽이 탭 없음으로 본다 */
  scopes: () => api<TradeScopes>("/api/v1/trades/scopes", { cache: "no-store" }),
};
