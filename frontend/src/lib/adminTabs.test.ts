import { describe, expect, it } from "vitest";
import { ADMIN_GROUPS, resolveAdminView } from "./adminTabs";

describe("ADMIN_GROUPS", () => {
  it("그룹과 하위 탭 구성 (계획 2026-12-02-admin-base)", () => {
    expect(ADMIN_GROUPS.map((g) => [g.id, g.tabs.map((t) => t.id)])).toEqual([
      ["trade", ["status", "listings"]],
      ["customer", ["inquiries", "users"]],
      ["review", ["review"]],
      ["data", ["data"]],
    ]);
  });
});

describe("resolveAdminView", () => {
  it("그룹·탭이 맞으면 그대로", () => {
    expect(resolveAdminView("trade", "listings")).toEqual({ group: "trade", tab: "listings" });
    expect(resolveAdminView("customer", "users")).toEqual({ group: "customer", tab: "users" });
  });

  it("탭이 없거나 모르는 값이면 그 그룹의 첫 탭", () => {
    expect(resolveAdminView("trade", null)).toEqual({ group: "trade", tab: "status" });
    expect(resolveAdminView("trade", "nope")).toEqual({ group: "trade", tab: "status" });
    // 다른 그룹의 탭 이름은 이 그룹의 탭이 아니다
    expect(resolveAdminView("customer", "status")).toEqual({ group: "customer", tab: "inquiries" });
  });

  it("그룹이 없거나 모르는 값이면 null (첫 화면)", () => {
    expect(resolveAdminView(null, null)).toBeNull();
    expect(resolveAdminView("nope", "status")).toBeNull();
    expect(resolveAdminView("", "status")).toBeNull();
  });
});
