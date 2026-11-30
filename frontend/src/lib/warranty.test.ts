import { describe, expect, it } from "vitest";
import { isWarrantyInput, koreanDateOf, warrantyEndDate } from "./warranty";

describe("보증기간", () => {
  it("빈 칸 또는 14~1080일만", () => {
    for (const ok of ["", "14", "90", "1080"]) expect(isWarrantyInput(ok)).toBe(true);
    for (const bad of ["0", "13", "1081", "-14", "14.5", "1e2"]) expect(isWarrantyInput(bad)).toBe(false);
  });

  it("등록일시(UTC)는 한국 날짜로 — 15시 UTC 부터 다음 날", () => {
    expect(koreanDateOf("20261130145959")).toBe("2026-11-30");
    expect(koreanDateOf("20261130230000")).toBe("2026-12-01");
  });

  it("끝나는 날 = 기준일 + 일수 (해 넘김·윤년)", () => {
    expect(warrantyEndDate("2026-11-30", 90)).toBe("2027-02-28");
    expect(warrantyEndDate("2028-02-15", 14)).toBe("2028-02-29");
  });
});
