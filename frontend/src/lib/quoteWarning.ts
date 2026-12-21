// 직접 구매 전 내 견적 안내 (GET /api/v1/trades/my-quote). 구매를 막지 않고 한 번 더 확인만 받는다
import { formatPrice } from "@/lib/format";
import { trade } from "@/messages/trade";
import type { MyQuote } from "@/types/trade";

export function quoteWarning(quote: MyQuote | null | undefined): { message: string; toQuotePurchase: boolean } | null {
  if (!quote) return null;
  if (quote.tradeStats === "quoteAccepted") {
    return { message: trade.purchase.quoteAcceptedWarning(formatPrice(quote.orderUnitPrice), quote.orderQuantity), toQuotePurchase: true };
  }
  return { message: trade.purchase.quotePendingWarning, toQuotePurchase: false };
}
