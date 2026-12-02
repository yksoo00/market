import { describe, expect, it } from "vitest";
import { trade } from "@/messages/trade";
import { adjustSchema } from "./quoteAdjust";

const schema = adjustSchema({ listedPrice: 1000, quantity: 2, today: "2026-12-01", currentPrice: 800, currentDate: "2026-12-10", low: null, high: null });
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
    const big = adjustSchema({ listedPrice: 2_000_000_000, quantity: 2, today: "2026-12-01", currentPrice: 1, currentDate: "2026-12-10", low: null, high: null });
    expect(big.safeParse({ orderUnitPrice: "2000000000", reqDeliDate: "2026-12-10" }).success).toBe(false);
  });
});

// 단가 범위 (사용자 결정 2026-12-02): 내 직전 제안과 상대 직전 제안 사이, 양 끝 제외. 서버 QuoteRange 와 같은 규칙
describe("adjustSchema 단가 범위", () => {
  const base = { listedPrice: 1000, quantity: 1, today: "2026-12-01", currentDate: "2026-12-10" };
  const ranged = adjustSchema({ ...base, currentPrice: 800, low: 800, high: 1000 });
  const parseR = (s: ReturnType<typeof adjustSchema>, price: string, date = "2026-12-20") => s.safeParse({ orderUnitPrice: price, reqDeliDate: date });

  it.each(["799", "1000"])("양 끝과 그 바깥 %s 는 단가 칸 오류, 범위 문구", (price) => {
    expect(parseR(ranged, price).error?.issues[0]).toMatchObject({ path: ["orderUnitPrice"], message: trade.adjust.validation.range(800, 1000) });
  });

  it.each(["801", "999"])("범위 안 %s 는 통과", (price) => {
    expect(parseR(ranged, price).success).toBe(true);
  });

  it("단가를 그대로 두고 날짜만 바꾸면 범위 끝(800)이어도 통과, 둘 다 그대로면 기존 안내", () => {
    expect(parseR(ranged, "800", "2026-12-20").success).toBe(true);
    expect(parseR(ranged, "800", "2026-12-10").error?.issues[0].message).toBe(trade.adjust.validation.unchanged);
  });

  it("사이에 정수가 없으면(800 과 801) 단가를 바꾸는 입력은 전용 문구, 날짜만 바꾸면 통과", () => {
    const empty = adjustSchema({ ...base, currentPrice: 801, low: 800, high: 801 });
    expect(parseR(empty, "800").error?.issues[0]).toMatchObject({ path: ["orderUnitPrice"], message: trade.adjust.validation.rangeEmpty });
    expect(parseR(empty, "801", "2026-12-20").success).toBe(true);
  });

  it("내 직전 제안을 모르면(한쪽 경계만) 그쪽만 검사한다", () => {
    const upperOnly = adjustSchema({ ...base, currentPrice: 900, low: null, high: 900 });
    expect(parseR(upperOnly, "899").success).toBe(true);
    expect(parseR(upperOnly, "950").error?.issues[0].message).toBe(trade.adjust.validation.range(null, 900));
    const lowerOnly = adjustSchema({ ...base, currentPrice: 800, low: 800, high: null });
    expect(parseR(lowerOnly, "801").success).toBe(true);
    expect(parseR(lowerOnly, "700").error?.issues[0].message).toBe(trade.adjust.validation.range(800, null));
  });
});
