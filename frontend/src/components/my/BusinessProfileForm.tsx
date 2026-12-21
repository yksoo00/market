"use client";

import { useState } from "react";
import { FormProvider, useForm } from "react-hook-form";
import { zodResolver } from "@hookform/resolvers/zod";
import { Button } from "@/components/ui/button";
import { FormField } from "@/components/auth/FormField";
import { FormError, SubmitButton } from "@/components/auth/FormStatus";
import { ManagerChangeForm } from "@/components/my/ManagerChangeForm";
import { ReadonlyField } from "@/components/my/ReadonlyField";
import { ContactMethodField } from "@/components/signup/ContactMethodField";
import { profileApi, REAUTH_REQUIRED } from "@/lib/api/profile";
import { applyServerError } from "@/lib/form";
import { businessProfileSchema, type BusinessProfileInput } from "@/lib/validation/profile";
import { my } from "@/messages/my";
import { UNREACHABLE } from "@/types/api";
import type { Profile } from "@/types/profile";

const t = my.profile;
const fields = ["email", "contactMethod", "companyTel", "companyAddress"] as const;

function valuesOf(p: Profile): BusinessProfileInput {
  return { email: p.email ?? "", contactMethod: p.contactMethod ?? "1", companyTel: p.companyTel ?? "", companyAddress: p.companyAddress ?? "" };
}

/** 20200101 → 2020-01-01 */
function formatDate(d: string | undefined): string | undefined {
  return d && /^\d{8}$/.test(d) ? `${d.slice(0, 4)}-${d.slice(4, 6)}-${d.slice(6)}` : d;
}

interface Props {
  profile: Profile;
  onChanged: (profile: Profile) => void;
  onReauthRequired: () => void;
}

/** 기업: 회사 정보는 보기만, 이메일·연락 수단·회사 전화·회사 주소 수정. 담당자는 본인인증 후 따로 바꾼다 */
export function BusinessProfileForm({ profile, onChanged, onReauthRequired }: Props) {
  const form = useForm<BusinessProfileInput>({
    resolver: zodResolver(businessProfileSchema),
    mode: "onTouched",
    reValidateMode: "onChange",
    defaultValues: valuesOf(profile),
  });
  const {
    handleSubmit,
    setError,
    reset,
    resetField,
    formState: { isValid, isDirty, isSubmitting },
  } = form;
  const [topError, setTopError] = useState<{ message: string; retry: boolean } | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [changingManager, setChangingManager] = useState(false);
  // 회사 정보 칸을 고치던 중(dirty)에도 보여야 해서 저장 안내와 따로 둔다
  const [managerDone, setManagerDone] = useState(false);

  const onSubmit = handleSubmit(async (v) => {
    setTopError(null);
    setNotice(null);
    const res = await profileApi.updateBusiness(v);
    if (res.ok) {
      reset(valuesOf(res.data));
      setNotice(t.saved);
      onChanged(res.data);
      return;
    }
    if (res.code === REAUTH_REQUIRED) {
      onReauthRequired();
      return;
    }
    const message = applyServerError(res, setError, fields, t.errors);
    if (message) setTopError({ message, retry: res.code === UNREACHABLE });
  });

  const onManagerChanged = (next: Profile) => {
    setChangingManager(false);
    setManagerDone(true);
    // 담당자 이메일도 바뀌었다. 입력하던 다른 칸은 두고 이메일 칸만 새 값으로
    resetField("email", { defaultValue: next.email ?? "" });
    onChanged(next);
  };

  return (
    <div className="flex flex-col gap-4">
      <ReadonlyField label={t.companyName} value={profile.companyName} />
      <ReadonlyField label={t.busRegId} value={profile.busRegId} />
      <ReadonlyField label={t.companyType} value={profile.companyType ? (t.companyTypes[profile.companyType] ?? profile.companyType) : undefined} />
      <ReadonlyField label={t.companyOpenDate} value={formatDate(profile.companyOpenDate)} />

      <section aria-label={t.manager.title} className="flex flex-col gap-4 border-t border-line-2 pt-4">
        <ReadonlyField label={t.managerName} value={profile.managerName} />
        <ReadonlyField label={t.phone} value={profile.phoneMasked} />
        {changingManager ? (
          <ManagerChangeForm onChanged={onManagerChanged} onReauthRequired={onReauthRequired} onClose={() => setChangingManager(false)} />
        ) : (
          <>
            {managerDone && (
              <p role="status" className="text-center text-[13px] text-green">
                {t.manager.done}
              </p>
            )}
            <Button
              type="button"
              variant="outline"
              onClick={() => {
                setManagerDone(false);
                setChangingManager(true);
              }}
              className="h-11 w-full"
            >
              {t.manager.change}
            </Button>
          </>
        )}
      </section>

      <FormProvider {...form}>
        <form onSubmit={onSubmit} noValidate className="flex flex-col gap-4 border-t border-line-2 pt-4">
          <FormError message={topError?.message ?? null} onRetry={topError?.retry ? () => void onSubmit() : undefined} />
          <FormField<BusinessProfileInput> inline="narrow" name="email" label={t.email} type="email" autoComplete="email" maxLength={100} />
          <FormField<BusinessProfileInput> inline="narrow" name="companyTel" label={t.companyTel} inputMode="tel" maxLength={20} />
          <FormField<BusinessProfileInput> inline="narrow" name="companyAddress" label={t.companyAddress} autoComplete="street-address" maxLength={200} />
          <ContactMethodField />
          {notice && !isDirty && (
            <p role="status" className="text-center text-[13px] text-green">
              {notice}
            </p>
          )}
          <SubmitButton label={t.save} disabled={!isDirty || !isValid} submitting={isSubmitting} />
        </form>
      </FormProvider>
    </div>
  );
}
