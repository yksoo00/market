import { describe, expect, it } from "vitest";
import { trade } from "@/messages/trade";
import { adjustSchema } from "./quoteAdjust";

const schema = adjustSchema({ listedPrice: 1000, quantity: 2, today: "2026-12-01", currentPrice: 800, currentDate: "2026-12-10" });
const parse = (orderUnitPrice: string, reqDeliDate: string) => schema.safeParse({ orderUnitPrice, reqDeliDate });
const issueOn = (orderUnitPrice: string, reqDeliDate: string) => parse(orderUnitPrice, reqDeliDate).error?.issues.map((i) => i.path[0]);

describe("adjustSchema", () => {
  it.each(["", "0", "1001", "800.5"])("단가 %j 는 거절", (price) => {
    expect(issueOn(price, "2026-12-20")).toContain("orderUnitPrice");
  });

  it("지난 날짜는 날짜 칸 오류", () => {
    expect(issueOn("900", "2026-11-30")).toEqual(["reqDeliDate"]);
  });

  it("둘 다 그대로면 단가 칸에 안내", () => {
    expect(parse("800", "2026-12-10").error?.issues[0]).toMatchObject({ path: ["orderUnitPrice"], message: trade.adjust.validation.unchanged });
  });

  it.each([
    ["900", "2026-12-10"],
    ["800", "2026-12-20"],
    ["1000", "2026-12-01"],
  ])("하나라도 바뀌면 통과 (%s, %s) — 단가는 숫자로", (price, date) => {
    expect(parse(price, date).data).toEqual({ orderUnitPrice: Number(price), reqDeliDate: date });
  });

  it("금액이 int 범위를 넘으면 거절", () => {
    const big = adjustSchema({ listedPrice: 2_000_000_000, quantity: 2, today: "2026-12-01", currentPrice: 1, currentDate: "2026-12-10" });
    expect(big.safeParse({ orderUnitPrice: "2000000000", reqDeliDate: "2026-12-10" }).success).toBe(false);
  });
});
