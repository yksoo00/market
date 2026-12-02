// 내 판매글 표의 "구매요청 N건" (GET /api/v1/trades/pending-counts). 확정·취소는 세지 않는다
import { trade } from "@/messages/trade";
import type { HeldQuantities, PendingCounts } from "@/types/trade";

/** 구매요청 상태 건수 표시. 없으면 null (화면엔 대시) */
export function pendingLabel(counts: PendingCounts | null, regDate: string): string | null {
  const n = counts?.[regDate] ?? 0;
  return n > 0 ? trade.pending.count(n) : null;
}

/** 재고 옆 "묶임 N" — 장바구니·수락된 견적·구매요청이 잡아 둔 수량 (GET /api/v1/trades/held-quantities). 없으면 null */
export function heldLabel(held: HeldQuantities | null, regDate: string): string | null {
  const n = held?.[regDate] ?? 0;
  return n > 0 ? trade.held.label(n) : null;
}

/** 받은 구매요청을 그 매물로 걸러 연다 */
export function salesHref(regDate: string): string {
  return `/my/activity?tab=requests&reg=${regDate}`;
}
