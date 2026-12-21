"use client";

import { useCallback, useEffect, useState } from "react";
import { FormError } from "@/components/auth/FormStatus";
import { BusinessProfileForm } from "@/components/my/BusinessProfileForm";
import { PersonalProfileForm } from "@/components/my/PersonalProfileForm";
import { ReauthForm } from "@/components/my/ReauthForm";
import { profileApi, REAUTH_REQUIRED } from "@/lib/api/profile";
import { my } from "@/messages/my";
import type { Profile } from "@/types/profile";

const t = my.profile;

type Stage = { kind: "reauth"; expired: boolean } | { kind: "loading" } | { kind: "error"; message: string } | { kind: "form"; profile: Profile };

/**
 * /my/profile: 비밀번호 재확인 → 내 정보 폼. 재확인은 서버가 로그인 세션 단위로 10분 기억하므로,
 * 들어오면 먼저 조회해 보고 403 REAUTH_REQUIRED 면 비밀번호 단계를 보인다. 폼에서 저장하다 10분이 지나도 같은 단계로 돌아간다(입력값은 버린다).
 */
export function ProfileEditor() {
  const [stage, setStage] = useState<Stage>({ kind: "loading" });

  const load = useCallback(async (expired: boolean) => {
    const res = await profileApi.get();
    if (res.ok) setStage({ kind: "form", profile: res.data });
    else if (res.code === REAUTH_REQUIRED) setStage({ kind: "reauth", expired });
    else setStage({ kind: "error", message: t.loadFailed });
  }, []);

  useEffect(() => {
    let alive = true;
    void profileApi.get().then((res) => {
      if (!alive) return;
      if (res.ok) setStage({ kind: "form", profile: res.data });
      else if (res.code === REAUTH_REQUIRED) setStage({ kind: "reauth", expired: false });
      else setStage({ kind: "error", message: t.loadFailed });
    });
    return () => {
      alive = false;
    };
  }, []);

  const onReauthRequired = useCallback(() => setStage({ kind: "reauth", expired: true }), []);
  const onChanged = useCallback((profile: Profile) => setStage({ kind: "form", profile }), []);

  switch (stage.kind) {
    case "loading":
      return <p className="py-8 text-center text-[13px] text-ink-3">{t.loading}</p>;
    case "error":
      return <FormError message={stage.message} onRetry={() => void load(false)} />;
    case "reauth":
      return <ReauthForm expired={stage.expired} onPassed={() => void load(true)} />;
    case "form":
      return stage.profile.kind === "BUSINESS" ? (
        <BusinessProfileForm profile={stage.profile} onChanged={onChanged} onReauthRequired={onReauthRequired} />
      ) : (
        <PersonalProfileForm profile={stage.profile} onChanged={onChanged} onReauthRequired={onReauthRequired} />
      );
  }
}
