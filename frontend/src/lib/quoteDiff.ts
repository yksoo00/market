// 견적 목록에서 직전 제안과 달라진 값만 골라낸다 (2026-12-02). 직전 값이 없으면(조정 전·이력 없음) 아무것도 보이지 않는다
import type { Trade } from "@/types/trade";

type Diffable = Pick<Trade, "orderUnitPrice" | "reqDeliDate" | "previousUnitPrice" | "previousReqDeliDate">;

const digits = (date: string | null) => (date ?? "").replace(/-/g, "");

export function quoteChanges(trade: Diffable): { price: number | null; date: string | null } {
  const price = trade.previousUnitPrice !== null && trade.previousUnitPrice !== trade.orderUnitPrice ? trade.previousUnitPrice : null;
  const date =
    trade.previousReqDeliDate !== null && digits(trade.previousReqDeliDate) !== digits(trade.reqDeliDate) ? trade.previousReqDeliDate : null;
  return { price, date };
}
