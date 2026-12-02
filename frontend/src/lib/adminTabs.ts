// 관리자 화면의 그룹·하위 탭 구성 (계획 2026-12-02-admin-base). 이름은 messages/admin.ts 가 id 로 찾는다.
// 지금은 틀뿐이라 모든 탭이 "준비 중"이다 — 기능이 붙으면 id 를 그대로 두고 내용만 채운다

export type AdminGroupId = "trade" | "customer" | "review" | "data";

export interface AdminGroup {
  id: AdminGroupId;
  tabs: readonly { id: string }[];
}

export const ADMIN_GROUPS: readonly AdminGroup[] = [
  { id: "trade", tabs: [{ id: "status" }, { id: "listings" }] },
  { id: "customer", tabs: [{ id: "inquiries" }, { id: "users" }] },
  { id: "review", tabs: [{ id: "review" }] },
  { id: "data", tabs: [{ id: "data" }] },
];

/**
 * URL 쿼리(group·tab)가 가리키는 화면. 그룹이 없거나 모르는 값이면 null(타일이 있는 첫 화면),
 * 탭이 없거나 그 그룹의 탭이 아니면 그 그룹의 첫 탭
 */
export function resolveAdminView(group: string | null, tab: string | null): { group: AdminGroupId; tab: string } | null {
  const found = ADMIN_GROUPS.find((g) => g.id === group);
  if (!found) return null;
  const picked = found.tabs.find((t) => t.id === tab) ?? found.tabs[0];
  return { group: found.id, tab: picked.id };
}
