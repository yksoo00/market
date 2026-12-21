"use client";

import { useState } from "react";
import { FormProvider, useForm } from "react-hook-form";
import { zodResolver } from "@hookform/resolvers/zod";
import { FormField } from "@/components/auth/FormField";
import { FormError, SubmitButton } from "@/components/auth/FormStatus";
import { profileApi } from "@/lib/api/profile";
import { applyServerError } from "@/lib/form";
import { reauthSchema, type ReauthInput } from "@/lib/validation/profile";
import { my } from "@/messages/my";
import { UNREACHABLE } from "@/types/api";

const t = my.profile;

interface Props {
  /** 10분이 지나 다시 묻는 것이면 true — 안내 문구를 바꾼다 */
  expired: boolean;
  onPassed: () => void;
}

/** 개인정보 화면 진입 전 비밀번호 재확인 */
export function ReauthForm({ expired, onPassed }: Props) {
  const form = useForm<ReauthInput>({ resolver: zodResolver(reauthSchema), mode: "onTouched", reValidateMode: "onChange", defaultValues: { password: "" } });
  const {
    handleSubmit,
    setError,
    formState: { isValid, isSubmitting },
  } = form;
  const [topError, setTopError] = useState<{ message: string; retry: boolean } | null>(null);

  const onSubmit = handleSubmit(async ({ password }) => {
    setTopError(null);
    const res = await profileApi.reauth(password);
    if (res.ok) {
      onPassed();
      return;
    }
    const message = applyServerError(res, setError, ["password"], t.errors);
    if (message) setTopError({ message, retry: res.code === UNREACHABLE });
  });

  return (
    <FormProvider {...form}>
      <form onSubmit={onSubmit} noValidate className="flex flex-col gap-4">
        <p role={expired ? "alert" : undefined} className="text-[13px] text-ink-2">
          {expired ? t.reauth.expired : t.reauth.desc}
        </p>
        <FormError message={topError?.message ?? null} onRetry={topError?.retry ? () => void onSubmit() : undefined} />
        <FormField<ReauthInput> inline="narrow" name="password" label={t.reauth.password} type="password" autoComplete="current-password" maxLength={32} autoFocus />
        <SubmitButton label={t.reauth.submit} disabled={!isValid} submitting={isSubmitting} />
      </form>
    </FormProvider>
  );
}
