"use client";

import { useState } from "react";
import { FormProvider, useForm, useWatch } from "react-hook-form";
import { zodResolver } from "@hookform/resolvers/zod";
import { Checkbox } from "@/components/ui/checkbox";
import { Label } from "@/components/ui/label";
import { FieldShell, FormField } from "@/components/auth/FormField";
import { FormError, SubmitButton } from "@/components/auth/FormStatus";
import { ReadonlyField } from "@/components/my/ReadonlyField";
import { ContactMethodField } from "@/components/signup/ContactMethodField";
import { profileApi, REAUTH_REQUIRED } from "@/lib/api/profile";
import { applyServerError } from "@/lib/form";
import { notifyProfileChanged } from "@/lib/profileSignal";
import { personalProfileSchema, type PersonalProfileInput } from "@/lib/validation/profile";
import { my } from "@/messages/my";
import { signup } from "@/messages/signup";
import { UNREACHABLE } from "@/types/api";
import type { Profile } from "@/types/profile";

const t = my.profile;
const fields = ["email", "nickname", "nicknameUsage", "address", "contactMethod"] as const;

function valuesOf(p: Profile): PersonalProfileInput {
  return {
    email: p.email ?? "",
    nickname: p.nickname ?? "",
    nicknameUsage: p.nicknameUsage ?? "N",
    address: p.address ?? "",
    contactMethod: p.contactMethod ?? "1",
  };
}

interface Props {
  profile: Profile;
  onChanged: (profile: Profile) => void;
  onReauthRequired: () => void;
}

/** 개인: 실명·휴대폰은 보기만, 이메일·별명·주소·연락 수단 수정 */
export function PersonalProfileForm({ profile, onChanged, onReauthRequired }: Props) {
  const form = useForm<PersonalProfileInput>({
    resolver: zodResolver(personalProfileSchema),
    mode: "onTouched",
    reValidateMode: "onChange",
    defaultValues: valuesOf(profile),
  });
  const {
    handleSubmit,
    setError,
    reset,
    control,
    formState: { isValid, isDirty, isSubmitting },
  } = form;
  const nicknameUsage = useWatch({ control, name: "nicknameUsage" });
  const [topError, setTopError] = useState<{ message: string; retry: boolean } | null>(null);
  const [saved, setSaved] = useState(false);

  const onSubmit = handleSubmit(async (v) => {
    setTopError(null);
    setSaved(false);
    const res = await profileApi.updatePersonal({
      email: v.email,
      // 별명을 안 쓰면 비워 보낸다 — 서버는 저장된 별명을 그대로 둔다
      nickname: v.nicknameUsage === "Y" ? v.nickname : null,
      nicknameUsage: v.nicknameUsage,
      address: v.address,
      contactMethod: v.contactMethod,
    });
    if (res.ok) {
      reset(valuesOf(res.data));
      setSaved(true);
      onChanged(res.data);
      notifyProfileChanged();
      return;
    }
    if (res.code === REAUTH_REQUIRED) {
      onReauthRequired();
      return;
    }
    if (res.code === "DUPLICATE_NICKNAME") {
      setError("nickname", { type: "server", message: t.errors.DUPLICATE_NICKNAME });
      return;
    }
    const message = applyServerError(res, setError, fields, t.errors);
    if (message) setTopError({ message, retry: res.code === UNREACHABLE });
  });

  return (
    <FormProvider {...form}>
      <form onSubmit={onSubmit} noValidate className="flex flex-col gap-4">
        <FormError message={topError?.message ?? null} onRetry={topError?.retry ? () => void onSubmit() : undefined} />
        <ReadonlyField label={t.name} value={profile.name} />
        <ReadonlyField label={t.phone} value={profile.phoneMasked} />
        <FormField<PersonalProfileInput> inline="narrow" name="email" label={t.email} type="email" autoComplete="email" maxLength={100} />
        <FieldShell label={t.nickname} inline="narrow">
          <Label className="min-h-11 flex-wrap gap-x-2 gap-y-0.5 py-1 text-[14px] font-normal cursor-pointer">
            <Checkbox
              id="nicknameUsage"
              checked={nicknameUsage === "Y"}
              onCheckedChange={(on) => form.setValue("nicknameUsage", on === true ? "Y" : "N", { shouldValidate: true, shouldDirty: true })}
            />
            <span className="whitespace-nowrap">{t.nicknameUse}</span>
            <span className="basis-full pl-6 text-xs text-ink-3">{signup.form.nicknameUseHint}</span>
          </Label>
        </FieldShell>
        {nicknameUsage === "Y" && (
          <FormField<PersonalProfileInput> inline="narrow" name="nickname" label={t.nickname} maxLength={20} />
        )}
        <FormField<PersonalProfileInput> inline="narrow" name="address" label={t.address} autoComplete="street-address" maxLength={200} />
        <ContactMethodField />
        {saved && !isDirty && (
          <p role="status" className="text-center text-[13px] text-green">
            {t.saved}
          </p>
        )}
        <SubmitButton label={t.save} disabled={!isDirty || !isValid} submitting={isSubmitting} />
      </form>
    </FormProvider>
  );
}
