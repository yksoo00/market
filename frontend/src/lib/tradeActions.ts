import { isFreeShare } from "@/lib/freeShare";
import type { Trade } from "@/types/trade";

export type RowAction = "complete" | "cancel" | "accept" | "adjust" | "reject" | "buy" | "requote";

/** 견적 조정은 합쳐서 3번 (서버 QuoteTurns.MAX_ADJUST) */
export const MAX_ADJUST = 3;

/** 협상 중 견적에서 내가 답할 차례인가 — 조정 횟수가 짝수면 판매자, 홀수면 구매자 */
export const isMyQuoteTurn = (adjustCount: number, asBuyer: boolean) => (adjustCount % 2 === 1) === asBuyer;

/**
 * 목록 한 줄에서 지금 누를 수 있는 버튼 (스펙 2026-10-20 "화면"). 표시용 — 서버가 상태 조건으로 다시 막는다.
 * 협상 중 견적: 차례인 쪽은 [수락]·[조정]·[거절](3번 다 쓰면 [조정] 없음), [취소]는 상대의 응답을 기다리는 쪽만 (2026-12-03).
 * 수락 뒤 구매자 [구매]·[취소], 판매자 [취소]. 거절 뒤 구매자 [재요청]·[취소]
 * (수락하면 수량이 묶이므로 수락된 견적도 양쪽이 취소할 수 있다, 2026-11-02).
 * 구매요청(직접 구매든 수락된 견적에서 이어진 행이든 같다): 구매자 [거래완료]·[취소], 판매자 [취소].
 * 무료나눔(주문 단가 0원)은 반대로 판매자 [거래완료]·[취소], 구매자 [취소] — 물건을 건넨 쪽이 확인한다 (이슈 44).
 */
export function rowActions(
  item: Pick<Trade, "tradeStats" | "adjustCount" | "listingCompleted" | "orderUnitPrice">,
  asBuyer: boolean,
): RowAction[] {
  // 견적서 한 건은 한 행이 끝까지 이어져(견적수락 → 구매요청 → 구매확정) 종류가 아니라 진행 상태로 정한다
  switch (item.tradeStats) {
    case "quoteRequested": {
      if (!isMyQuoteTurn(item.adjustCount, asBuyer)) return ["cancel"];
      const reply: RowAction[] = item.adjustCount < MAX_ADJUST ? ["accept", "adjust", "reject"] : ["accept", "reject"];
      return reply;
    }
    case "quoteAccepted":
      return asBuyer ? ["buy", "cancel"] : ["cancel"];
    case "quoteRejected":
      if (!asBuyer) return [];
      // 판매완료 매물은 다시 견적을 보낼 수 없다
      return item.listingCompleted ? ["cancel"] : ["requote", "cancel"];
    case "requested": {
      const completer = isFreeShare(item.orderUnitPrice) ? !asBuyer : asBuyer;
      return completer ? ["complete", "cancel"] : ["cancel"];
    }
    default:
      return [];
  }
}
