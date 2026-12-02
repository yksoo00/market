"use client";

import { useEffect, useState, type ReactNode } from "react";
import { FormError } from "@/components/auth/FormStatus";
import { adminApi } from "@/lib/api/admin";
import { admin } from "@/messages/admin";

/**
 * 관리자 화면의 문. 들어올 때 서버에 관리자인지 다시 묻는다(me.admin 은 헤더 버튼용 표시일 뿐, 계획 2026-12-02-admin-base).
 * 403 이면 안내만, 그 밖의 실패(네트워크·서버 오류·세션 만료)는 "권한 없음"이 아니라 다시 시도를 보인다.
 * 화면 표시용 확인이고 실제 권한은 서버의 /api/v1/admin/** 관문이다
 */
export function AdminGate({ children }: { children: ReactNode }) {
  const [state, setState] = useState<"checking" | "ok" | "forbidden" | "error">("checking");
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    let active = true;
    void adminApi.check().then((result) => {
      if (!active) return;
      if (result.ok) setState("ok");
      else setState(result.code === "FORBIDDEN" ? "forbidden" : "error");
    });
    return () => {
      active = false;
    };
  }, [attempt]);

  if (state === "ok") return <>{children}</>;
  if (state === "forbidden") return <p className="px-1 py-6 text-sm text-ink-2">{admin.forbidden}</p>;
  if (state === "error") {
    return (
      <FormError
        message={admin.checkFailed}
        onRetry={() => {
          setState("checking");
          setAttempt((n) => n + 1);
        }}
      />
    );
  }
  return <p className="px-1 py-6 text-sm text-ink-2">{admin.checking}</p>;
}
