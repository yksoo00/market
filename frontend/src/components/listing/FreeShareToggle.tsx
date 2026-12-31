"use client";

import { useFormContext } from "react-hook-form";
import { cn } from "cn";
import { listing } from "@/messages/listing";

const t = listing.form;

/**
 * 단가 칸 옆 [무료나눔] 토글 (이슈 44). 켜짐 = 단가 "0" — 따로 상태를 두지 않아 직접 0 을 쳐도 같다.
 * 켜면 0 으로 채우고, 끄면 칸을 비워 판매자가 새 단가를 입력하게 한다
 */
export function FreeShareToggle({ price }: { price: string }) {
  const { setValue } = useFormContext<{ salesUnitPrice: string }>();
  const on = price === "0";
  return (
    <button
      type="button"
      aria-pressed={on}
      onClick={() => setValue("salesUnitPrice", on ? "" : "0", { shouldValidate: true, shouldDirty: true, shouldTouch: true })}
      className={cn(
        "h-11 shrink-0 px-3.5 rounded-md border text-[13px] font-semibold",
        on ? "border-green bg-green text-white" : "border-line text-ink-2 hover:border-green hover:text-green",
      )}
    >
      {t.freeShareToggle}
    </button>
  );
}
