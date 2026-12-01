"use client";

import { useWatch } from "react-hook-form";
import { FormField } from "@/components/auth/FormField";
import { MIN_MAKE_DATE, USED_STATE, type ListingFormInput } from "@/lib/validation/listing";
import { listing } from "@/messages/listing";

const t = listing.form;

/** 제조년월일(선택)과 사용기간(중고일 때만 보임). 등록·수정 폼이 같이 쓴다. today = 한국 날짜 YYYY-MM-DD */
export function UsageFields({ today }: { today: string }) {
  const used = useWatch<ListingFormInput>({ name: "prodState" }) === USED_STATE;
  return (
    <>
      <FormField<ListingFormInput> inline name="makeDate" label={t.makeDate} type="date" min={MIN_MAKE_DATE} max={today} />
      {used && (
        <FormField<ListingFormInput> inline name="usePeriod" label={t.usePeriod} inputMode="numeric" maxLength={3} placeholder={t.usePeriodPlaceholder} className="font-mono tabular-nums" />
      )}
    </>
  );
}
