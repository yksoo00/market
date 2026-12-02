import Link from "next/link";
import { Icon, type IconName } from "@/components/common/Icon";
import { ADMIN_GROUPS, type AdminGroupId } from "@/lib/adminTabs";
import { admin } from "@/messages/admin";

// 그룹마다 쓰는 아이콘 (Icon 에 있는 것 중에서)
const ICONS: Record<AdminGroupId, IconName> = {
  trade: "cart",
  customer: "user",
  review: "bell",
  data: "file",
};

/** 관리자 첫 화면의 아이콘 타일. 누르면 그 그룹의 첫 하위 탭이 바로 열린다 (링크라 같은 칸에서 바뀐다) */
export function AdminTiles() {
  return (
    <ul className="grid grid-cols-2 @3xl:grid-cols-4 gap-3">
      {ADMIN_GROUPS.map((group) => (
        <li key={group.id}>
          <Link
            href={`/admin?group=${group.id}`}
            className="h-full flex flex-col items-center gap-2 rounded-[10px] border border-line bg-surface px-3 py-6 text-center outline-none hover:border-primary focus-visible:ring-2 focus-visible:ring-primary/40"
          >
            <span className="size-12 rounded-xl bg-primary-soft text-primary-dark flex items-center justify-center">
              <Icon name={ICONS[group.id]} size={22} />
            </span>
            <span className="text-[15px] font-semibold">{admin.groups[group.id]}</span>
            <span className="text-xs text-ink-2">{group.tabs.map((t) => admin.tabs[t.id as keyof typeof admin.tabs]).join(" · ")}</span>
          </Link>
        </li>
      ))}
    </ul>
  );
}
