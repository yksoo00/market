import { describe, expect, it } from "vitest";
import type { Trade, TradeStats, TradeType } from "@/types/trade";
import { rowActions } from "./tradeActions";

const row = (tradeType: TradeType, tradeStats: TradeStats, adjustCount = 0): Trade => ({
  tradeId: "26102010001",
  tradeType,
  tradeStats,
  sellerId: "s",
  regDate: "20261020100000",
  prodName: "서버",
  orderQuantity: 1,
  salesUnitPrice: 1000,
  orderUnitPrice: 900,
  amount: 900,
  reqDeliDate: null,
  remarks: null,
  counterpartNickname: null,
  photo: null,
  adjustCount,
  previousUnitPrice: null,
  previousReqDeliDate: null,
  adjustLow: null,
  adjustHigh: null,
  stockShort: false,
  listingCompleted: false,
});

describe("rowActions", () => {
  it.each([
    ["quote", "quoteAccepted", true, ["buy", "cancel"]],
    ["quote", "quoteRejected", true, ["requote", "cancel"]],
    ["purchase", "requested", true, ["complete", "cancel"]],
    ["purchase", "confirmed", true, []],
    ["quote", "quoteAccepted", false, ["cancel"]],
    ["quote", "quoteRejected", false, []],
    ["purchase", "requested", false, ["cancel"]],
    ["purchase", "confirmed", false, []],
    // 수락된 견적에서 이어진 행 — 종류는 견적이어도 진행 상태가 구매요청이면 구매 줄과 같다
    ["quote", "requested", true, ["complete", "cancel"]],
    ["quote", "requested", false, ["cancel"]],
    ["quote", "confirmed", true, []],
  ] as const)("%s/%s 구매자=%s → %j", (type, stats, asBuyer, expected) => {
    expect(rowActions(row(type, stats), asBuyer)).toEqual(expected);
  });

  // 무료나눔(주문 단가 0원)은 판매자가 거래완료 (이슈 44)
  it.each([
    [true, ["cancel"]],
    [false, ["complete", "cancel"]],
  ] as const)("무료나눔 구매요청 구매자=%s → %j", (asBuyer, expected) => {
    expect(rowActions({ ...row("purchase", "requested"), orderUnitPrice: 0 }, asBuyer)).toEqual(expected);
  });

  it("판매완료 매물의 거절 견적은 [재요청] 없이 [취소]만 — 눌러도 서버가 거절한다", () => {
    expect(rowActions({ ...row("quote", "quoteRejected"), listingCompleted: true }, true)).toEqual(["cancel"]);
  });

  // 협상 중: 횟수가 짝수면 판매자, 홀수면 구매자 차례. 합쳐서 3번 (2026-12-01)
  it.each([
    [0, true, ["cancel"]],
    [0, false, ["accept", "adjust", "reject"]],
    [1, true, ["accept", "adjust", "reject"]],
    [1, false, ["cancel"]],
    [2, true, ["cancel"]],
    [2, false, ["accept", "adjust", "reject"]],
    [3, true, ["accept", "reject"]],
    [3, false, ["cancel"]],
  ] as const)("견적요청 조정 %i번 구매자=%s → %j", (count, asBuyer, expected) => {
    expect(rowActions(row("quote", "quoteRequested", count), asBuyer)).toEqual(expected);
  });
});
