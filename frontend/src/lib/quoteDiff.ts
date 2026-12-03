// 견적 목록에서 직전 제안과 달라진 값만 골라낸다 (2026-12-02). 직전 값이 없으면(조정 전·이력 없음) 아무것도 보이지 않는다
import type { Trade } from "@/types/trade";
import { formatPrice } from "./format";
import { toDateInput } from "./validation/quoteAdjust";
import { trade as messages } from "@/messages/trade";

type Diffable = Pick<Trade, "orderUnitPrice" | "reqDeliDate" | "previousUnitPrice" | "previousReqDeliDate">;

const digits = (date: string | null) => (date ?? "").replace(/-/g, "");

export function quoteChanges(trade: Diffable): { price: number | null; date: string | null } {
  const price = trade.previousUnitPrice !== null && trade.previousUnitPrice !== trade.orderUnitPrice ? trade.previousUnitPrice : null;
  const date =
    trade.previousReqDeliDate !== null && digits(trade.previousReqDeliDate) !== digits(trade.reqDeliDate) ? trade.previousReqDeliDate : null;
  return { price, date };
}

/** 수락·거절 확인 문구 아래에 직전 제안에서 바뀐 값을 붙인다 — 조정 버튼이 없는 차례에도 결정 직전에 보이게 */
export function withQuoteChanges(text: string, item: Diffable): string {
  const t = messages.adjust;
  const { price, date } = quoteChanges(item);
  const lines = [
    price === null ? null : t.changed(t.orderUnitPrice, formatPrice(price), formatPrice(item.orderUnitPrice)),
    date === null ? null : t.changed(t.reqDeliDate, toDateInput(date), item.reqDeliDate ? toDateInput(item.reqDeliDate) : "-"),
  ].filter((line) => line !== null);
  return lines.length === 0 ? text : `${text}\n\n${lines.join("\n")}`;
}
