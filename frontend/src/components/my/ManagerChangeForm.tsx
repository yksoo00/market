"use client";

import { useState } from "react";
import { FormProvider, useForm } from "react-hook-form";
import { zodResolver } from "@hookform/resolvers/zod";
import { ShieldCheck } from "lucide-react";
import { Button } from "@/components/ui/button";
import { FieldShell, FormField } from "@/components/auth/FormField";
import { FormError, SubmitButton } from "@/components/auth/FormStatus";
import { IdentityVerifyButton } from "@/components/auth/IdentityVerifyButton";
import { profileApi, REAUTH_REQUIRED } from "@/lib/api/profile";
import { applyServerError } from "@/lib/form";
import { managerSchema, type ManagerInput } from "@/lib/validation/profile";
import { my } from "@/messages/my";
import { UNREACHABLE } from "@/types/api";
import type { Profile } from "@/types/profile";

const t = my.profile.manager;
const fields = ["name", "phone", "email"] as const;

interface Props {
  onChanged: (profile: Profile) => void;
  onReauthRequired: () => void;
  onClose: () => void;
}

/** 기업 담당자 교체: 새 담당자 본인인증 → 이름·휴대폰·이메일을 한 번에. 기업 정보 폼과 별도 form (form 은 겹칠 수 없다) */
export function ManagerChangeForm({ onChanged, onReauthRequired, onClose }: Props) {
  const form = useForm<ManagerInput>({
    resolver: zodResolver(managerSchema),
    mode: "onTouched",
    reValidateMode: "onChange",
    defaultValues: { name: "", phone: "", email: "" },
  });
  const {
    handleSubmit,
    setError,
    formState: { isValid, isSubmitting },
  } = form;
  // TODO(본인인증 업체 계약 전): IdentityVerifyButton 이 stub 토큰을 준다. 서버는 로컬에서만 stub 을 받는다
  const [token, setToken] = useState<string | null>(null);
  const [topError, setTopError] = useState<{ message: string; retry: boolean } | null>(null);

  const onSubmit = handleSubmit(async (v) => {
    if (!token) return;
    setTopError(null);
    const res = await profileApi.changeManager({ verificationToken: token, ...v });
    if (res.ok) {
      onChanged(res.data);
      return;
    }
    if (res.code === REAUTH_REQUIRED) {
      onReauthRequired();
      return;
    }
    // 본인인증이 만료됐으면 다시 인증하게 버튼을 되돌린다
    if (res.code === "VERIFICATION_EXPIRED") setToken(null);
    const message = applyServerError(res, setError, fields, my.profile.errors);
    if (message) setTopError({ message, retry: res.code === UNREACHABLE });
  });

  return (
    <FormProvider {...form}>
      <form onSubmit={onSubmit} noValidate className="flex flex-col gap-4 rounded-md border border-line p-4">
        <p className="text-[13px] text-ink-2">{t.desc}</p>
        <FormError message={topError?.message ?? null} onRetry={topError?.retry ? () => void onSubmit() : undefined} />
        <FieldShell label={t.verify} inline="narrow">
          {token ? (
            <p role="status" className="h-11 flex items-center gap-1.5 rounded-md bg-green-soft px-3 text-[14px] font-bold text-green">
              <ShieldCheck size={18} /> {t.verified}
            </p>
          ) : (
            <IdentityVerifyButton onVerified={setToken} />
          )}
        </FieldShell>
        <fieldset disabled={!token} className="flex min-w-0 flex-col gap-4 disabled:opacity-60">
          <FormField<ManagerInput> inline="narrow" name="name" id="managerName" label={t.name} autoComplete="name" maxLength={30} />
          <FormField<ManagerInput> inline="narrow" name="phone" id="managerPhone" label={t.phone} placeholder={t.phonePlaceholder} inputMode="numeric" autoComplete="tel" maxLength={11} />
          <FormField<ManagerInput> inline="narrow" name="email" id="managerEmail" label={t.email} type="email" autoComplete="email" maxLength={100} />
        </fieldset>
        <div className="flex gap-2">
          <Button type="button" variant="outline" onClick={onClose} className="h-11 flex-1">
            {t.cancel}
          </Button>
          <div className="flex-1">
            <SubmitButton label={t.submit} disabled={!token || !isValid} submitting={isSubmitting} />
          </div>
        </div>
      </form>
    </FormProvider>
  );
}
