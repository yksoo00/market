import type { Metadata } from "next";
import Link from "next/link";
import { AdminGate } from "@/components/admin/AdminGate";
import { AdminTiles } from "@/components/admin/AdminTiles";
import { RequireLogin } from "@/components/auth/RequireLogin";
import { MyTabs } from "@/components/my/MyTabs";
import { ADMIN_GROUPS, resolveAdminView } from "@/lib/adminTabs";
import type { RawSearchParams } from "@/lib/search";
import { admin } from "@/messages/admin";

export const metadata: Metadata = { title: admin.page.title };

const first = (v: string | string[] | undefined) => (Array.isArray(v) ? v[0] : v) ?? null;

// 관리자 기본 틀 (계획 2026-12-02-admin-base): 첫 화면 = 아이콘 타일, 그룹을 고르면 그 그룹의 하위 탭.
// 그룹·탭은 주소(?group=&tab=)가 원본이라 새로고침해도 유지되고, 모르는 값이면 첫 화면. 내용은 아직 모두 "준비 중"
export default async function AdminPage({ searchParams }: { searchParams: Promise<RawSearchParams> }) {
  const raw = await searchParams;
  const view = resolveAdminView(first(raw.group), first(raw.tab));
  const group = view ? ADMIN_GROUPS.find((g) => g.id === view.group) : undefined;

  return (
    <main className="flex-1 min-h-0 overflow-y-auto px-4 @md:px-6 py-4 @md:py-6">
      <div className="w-full max-w-300 mx-auto flex flex-col gap-3 @md:gap-4">
        <div className="flex flex-col gap-1 px-1">
          <h1 className="text-xl font-bold">
            <Link href="/admin" className="outline-none focus-visible:underline">
              {admin.page.title}
            </Link>
          </h1>
          <p className="text-[13px] text-ink-2">{admin.page.subtitle}</p>
        </div>
        <RequireLogin>
          <AdminGate>
            {view && group ? (
              <>
                <div className="overflow-x-auto flex flex-col gap-2">
                  <MyTabs
                    label={admin.page.title}
                    current={view.group}
                    tabs={ADMIN_GROUPS.map((g) => ({ key: g.id, label: admin.groups[g.id], href: `/admin?group=${g.id}` }))}
                  />
                  <MyTabs
                    label={admin.groups[view.group]}
                    current={view.tab}
                    tabs={group.tabs.map((t) => ({
                      key: t.id,
                      label: admin.tabs[t.id as keyof typeof admin.tabs],
                      href: `/admin?group=${view.group}&tab=${t.id}`,
                    }))}
                  />
                </div>
                <p className="px-1 py-10 text-center text-sm text-ink-2">{admin.preparing}</p>
              </>
            ) : (
              <AdminTiles />
            )}
          </AdminGate>
        </RequireLogin>
      </div>
    </main>
  );
}
