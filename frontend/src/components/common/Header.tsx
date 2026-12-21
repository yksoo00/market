"use client";

import Link from "next/link";
import { usePathname } from "next/navigation";
import { useEffect, useState } from "react";
import { AppLauncher } from "@/components/common/AppLauncher";
import { CartButton } from "@/components/common/CartButton";
import { Icon } from "@/components/common/Icon";
import { useTileOpen, useTileWorkspace } from "@/components/common/TileWorkspaceContext";
import { UserMenu } from "@/components/common/UserMenu";
import { useIsFramed } from "@/hooks/useIsFramed";
import { authApi } from "@/lib/api/auth";
import { COMPARE_HREF } from "@/lib/compare";
import { onProfileChanged } from "@/lib/profileSignal";
import { screenOf } from "@/lib/tileScreens";
import { admin as adminText } from "@/messages/admin";
import { dev } from "@/messages/dev";
import { home as t } from "@/messages/home";

const navHrefs = [COMPARE_HREF, "/inquiries"];

export function Header() {
  // 경로 전체가 아니라 "로그인 화면인가"만 본다 (아래 effect 주석)
  // 로그인은 타일 큐의 칸(iframe)에서도 일어나므로 주소창 칸이든 다른 칸이든 로그인 화면이 열려 있는지를 본다
  const { panes } = useTileWorkspace();
  const openTile = useTileOpen();
  const onLoginPage = usePathname() === "/login" || panes.some((p) => screenOf(p.path).id === "auth");
  const framed = useIsFramed();
  const [profile, setProfile] = useState<{ nickname: string; kind: "PERSONAL" | "BUSINESS"; admin: boolean } | null>(null);
  const [sessionChecked, setSessionChecked] = useState(false);

  useEffect(() => {
    // 서브 타일(iframe) 안에서는 헤더 자체를 안 그리므로 세션 조회도 건너뛴다.
    if (framed) return;
    let active = true;
    void authApi.me().then((result) => {
      if (!active) return;
      setProfile(result.ok ? result.data : null);
      setSessionChecked(true);
    });
    return () => {
      active = false;
    };
    // 헤더가 루트 레이아웃에 있어 페이지를 옮겨도 다시 마운트되지 않는다. 로그인은 /login을 벗어나는
    // 이동으로 끝나므로, /login에 들어오고 나갈 때만 세션을 다시 확인한다. 경로가 바뀔 때마다 조회하면
    // 비로그인 사용자는 이동마다 401 + refresh 시도 요청이 나간다.
  }, [framed, onLoginPage]);

  // 개인정보에서 별명을 바꾸면 새로고침 없이 사용자 메뉴의 이름이 바뀌게
  useEffect(() => {
    if (framed) return;
    return onProfileChanged(() => {
      void authApi.me().then((result) => {
        if (result.ok) setProfile(result.data);
      });
    });
  }, [framed]);

  if (framed) return null;

  return (
    // data-tile-from-home: 헤더 링크는 홈 칸에서 연 것처럼 새 주기능으로 연다 (메뉴는 포털이라 메뉴 내용에도 따로 붙인다)
    <header data-hide-in-tile data-tile-from-home className="h-13 md:h-14 shrink-0 px-4 md:px-6 flex items-center gap-3 md:gap-7 bg-primary text-white">
      {/* 로고는 항상 홈 한 칸. 나머지 헤더 링크는 새 주기능 */}
      <Link href="/" data-tile="reset" className="flex items-center gap-2">
        <span className="w-7 h-7 rounded-md bg-green flex items-center justify-center">
          <Icon name="logo" size={17} strokeWidth={2.2} />
        </span>
        <span className="text-lg font-bold tracking-tight">{t.brand}</span>
      </Link>

      <nav className="hidden md:flex items-center gap-5 text-sm font-medium">
        {t.nav.map((label, i) => (
          <Link key={label} href={navHrefs[i]} className="text-on-primary hover:text-white">
            {label}
          </Link>
        ))}
        {/* 로컬 전용 임시 테이블 바로가기 — 화면과 같은 조건(app/dev/tables/page.tsx)일 때만 (2026-10-30) */}
        {process.env.NEXT_PUBLIC_DEV_TOOLS === "true" && (
          <Link href="/dev/tables" className="px-2 py-0.5 rounded border border-on-primary/50 text-on-primary hover:text-white whitespace-nowrap">
            {dev.headerLink}
          </Link>
        )}
      </nav>

      <span className="grow" />

      <Link href="/notifications" aria-label="알림" className="md:hidden w-11 h-11 flex items-center justify-center text-on-primary">
        <Icon name="bell" />
      </Link>
      {/* 앱 메뉴(∷) + 로그인/사용자 메뉴. 회원가입은 로그인 화면의 개인·기업 탭에서만 (사용자 지시, 2026-10-13) */}
      <div className="flex items-center gap-2">
        {/* 관리자에게만 (me.admin 은 표시용 — 들어가면 /admin 이 서버에 다시 묻는다, 계획 2026-12-02-admin-base) */}
        {profile?.admin && (
          <Link href="/admin" className="px-2 py-0.5 rounded border border-on-primary/50 text-[13px] font-medium text-on-primary hover:text-white whitespace-nowrap">
            {adminText.headerLink}
          </Link>
        )}
        {profile && <CartButton />}
        <AppLauncher />
        {profile ? (
          <UserMenu
            nickname={profile.nickname}
            kind={profile.kind}
            onLoggedOut={() => {
              setProfile(null);
              setSessionChecked(true);
              // 마이페이지처럼 로그인이 필요한 화면(옆 칸 포함)에 이전 사용자의 내용이 남지 않게 홈 전체화면으로 리셋 (로고와 같은 동작)
              openTile("/", true);
            }}
          />
        ) : sessionChecked ? (
          <Link href="/login" className="w-[60px] h-[34px] flex items-center justify-center rounded-md bg-green text-white text-[13px] font-bold">
            {t.login}
          </Link>
        ) : (
          // 로그인 버튼과 같은 폭을 미리 잡아 세션 확인이 끝날 때 앱 메뉴가 밀리지 않게
          <span aria-hidden="true" className="w-[60px] h-[34px]" />
        )}
      </div>
    </header>
  );
}
