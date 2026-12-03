import { describe, expect, it } from "vitest";
import type { TradeTrailLine } from "@/types/trade";
import { formatTrailTime, lastChange, withChanges } from "./tradeTrail";

const line = (unitPrice: number | null, reqDeliDate: string | null): TradeTrailLine => ({
  at: "20261203000000",
  action: "adjust",
  actor: "seller",
  unitPrice,
  quantity: 1,
  reqDeliDate,
});

describe("formatTrailTime", () => {
  it("서버의 UTC 14자리를 한국 시각으로 — 날짜가 넘어간다", () => {
    expect(formatTrailTime("20261203150500")).toBe("2026-12-04 00:05");
    expect(formatTrailTime("20261203010203")).toBe("2026-12-03 10:02");
  });
  it("형식이 아니면 그대로", () => {
    expect(formatTrailTime("x")).toBe("x");
  });
});

describe("withChanges", () => {
  it("직전 줄과 달라진 단가·납품희망일에 직전 값을 붙인다. 첫 줄은 없음", () => {
    const rows = withChanges([line(800, "20991130"), line(900, "20991130"), line(900, "2099-12-01")]);
    expect(rows.map((r) => [r.previousPrice, r.previousDate])).toEqual([
      [null, null],
      [800, null],
      [null, "20991130"],
    ]);
  });
  it("표기만 다른 같은 날짜는 바뀐 것이 아니다", () => {
    expect(withChanges([line(800, "20991130"), line(800, "2099-11-30")])[1].previousDate).toBeNull();
  });
});

describe("lastChange", () => {
  it("값이 바뀐 마지막 줄 — 값이 그대로인 수락 줄은 건너뛴다", () => {
    const found = lastChange([line(800, "20991130"), line(950, "20991130"), line(950, "20991130")]);
    expect([found?.previousPrice, found?.unitPrice]).toEqual([800, 950]);
  });
  it("바뀐 적이 없으면 null", () => {
    expect(lastChange([line(800, "20991130"), line(800, "20991130")])).toBeNull();
    expect(lastChange([])).toBeNull();
  });
});
