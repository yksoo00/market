"use client";

import type { SyntheticEvent } from "react";
import { useFormContext, useWatch } from "react-hook-form";
import { FormField } from "@/components/auth/FormField";
import { MIN_MAKE_DATE, USED_STATE, type ListingFormInput } from "@/lib/validation/listing";
import { listing } from "@/messages/listing";

const t = listing.form;

/** 제조년월일(선택)과 사용기간(중고일 때만 보임). 등록·수정 폼이 같이 쓴다. today = 한국 날짜 YYYY-MM-DD */
export function UsageFields({ today }: { today: string }) {
  const used = useWatch<ListingFormInput>({ name: "prodState" }) === USED_STATE;
  const { getValues, setValue, trigger } = useFormContext<ListingFormInput>();
  // 날짜 칸을 덜 채우거나 없는 날짜면 브라우저가 값을 빈 글자로 준다. 선택 칸이라 그대로 두면 말없이 빠지므로(수정에선 지워진다) 따로 알린다
  const checkIncomplete = (e: SyntheticEvent) => {
    const bad = (e.target as HTMLInputElement).validity.badInput;
    if (bad === Boolean(getValues("makeDateIncomplete"))) return;
    setValue("makeDateIncomplete", bad);
    void trigger("makeDate");
  };
  return (
    <>
      <div className="contents" onKeyUp={checkIncomplete} onBlur={checkIncomplete}>
        <FormField<ListingFormInput> inline name="makeDate" label={t.makeDate} type="date" min={MIN_MAKE_DATE} max={today} />
      </div>
      {used && (
        <FormField<ListingFormInput> inline name="usePeriod" label={t.usePeriod} inputMode="numeric" maxLength={3} placeholder={t.usePeriodPlaceholder} className="font-mono tabular-nums" />
      )}
    </>
  );
}
