import { describe, expect, it } from "vitest";
import { formatTradeDate } from "./historyFormat";

describe("formatTradeDate", () => {
  it("14자리 확정일시(UTC)를 한국 시각으로 날짜와 분까지 보인다", () => {
    expect(formatTradeDate("20261015033045")).toBe("2026-10-15 12:30");
  });

  it("UTC 15시 이후는 한국 다음 날이다", () => {
    expect(formatTradeDate("20261231150000")).toBe("2027-01-01 00:00");
  });

  it("형식이 틀린 값은 그대로 돌려준다", () => {
    expect(formatTradeDate("2026-10-15")).toBe("2026-10-15");
    expect(formatTradeDate("")).toBe("");
  });
});
