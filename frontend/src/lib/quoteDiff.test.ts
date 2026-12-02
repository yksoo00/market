import { describe, expect, it } from "vitest";
import { quoteChanges } from "./quoteDiff";

const row = (over: Partial<Parameters<typeof quoteChanges>[0]>) => ({
  orderUnitPrice: 900,
  reqDeliDate: "20991201",
  previousUnitPrice: 800,
  previousReqDeliDate: "20991130",
  ...over,
});

describe("quoteChanges", () => {
  it("직전 값과 달라진 항목만 돌려준다", () => {
    expect(quoteChanges(row({}))).toEqual({ price: 800, date: "20991130" });
    expect(quoteChanges(row({ previousReqDeliDate: "20991201" }))).toEqual({ price: 800, date: null });
    expect(quoteChanges(row({ previousUnitPrice: 900 }))).toEqual({ price: null, date: "20991130" });
  });

  it("직전 값이 없으면(조정 전·이력 없음) 아무것도 보이지 않는다", () => {
    expect(quoteChanges(row({ previousUnitPrice: null, previousReqDeliDate: null }))).toEqual({ price: null, date: null });
  });

  it("직전과 지금이 모두 같으면 아무것도 보이지 않는다", () => {
    expect(quoteChanges(row({ previousUnitPrice: 900, previousReqDeliDate: "20991201" }))).toEqual({ price: null, date: null });
  });
});
