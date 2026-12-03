import { describe, expect, it } from "vitest";
import { quoteWarning } from "./quoteWarning";

const quote = (tradeStats: "quoteRequested" | "quoteAccepted") => ({ tradeId: "26120310001", tradeStats, orderUnitPrice: 900, orderQuantity: 3 });

describe("quoteWarning", () => {
  it("견적이 없으면 안내 없음", () => {
    expect(quoteWarning(null)).toBeNull();
    expect(quoteWarning(undefined)).toBeNull();
  });

  it("대기 견적은 안내만, 수락 견적은 견적 단가 구매 길도 안내", () => {
    expect(quoteWarning(quote("quoteRequested"))?.toQuotePurchase).toBe(false);
    expect(quoteWarning(quote("quoteAccepted"))?.toQuotePurchase).toBe(true);
    expect(quoteWarning(quote("quoteAccepted"))?.message).toContain("900");
  });
});
