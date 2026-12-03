"use client";

import { useEffect, useState } from "react";
import { FormProvider, useForm, useWatch } from "react-hook-form";
import { zodResolver } from "@hookform/resolvers/zod";
import { FormField } from "@/components/auth/FormField";
import { FormError, SubmitButton } from "@/components/auth/FormStatus";
import { Dialog, DialogContent, DialogDescription, DialogTitle } from "@/components/ui/dialog";
import { tradesApi } from "@/lib/api/trades";
import { formatPrice } from "@/lib/format";
import { applyServerError } from "@/lib/form";
import { quoteChanges } from "@/lib/quoteDiff";
import { todayInSeoul } from "@/lib/listingForm";
import { MAX_ADJUST } from "@/lib/tradeActions";
import { adjustSchema, toDateInput, type AdjustFormInput, type AdjustFormOutput } from "@/lib/validation/quoteAdjust";
import { trade } from "@/messages/trade";
import type { Trade } from "@/types/trade";

const t = trade.adjust;

interface Props {
  item: Trade;
  onClose: () => void;
  /** 조정 성공 — 줄을 응답 값으로 바꾼다 */
  onAdjusted: (updated: Trade) => void;
  /** 그 사이 상대가 처리했거나 차례가 바뀜 — 문구를 보이고 목록을 다시 읽는다 */
  onStale: (message: string) => void;
}

/** 견적 조정 창 (스펙 2026-12-01-quote-adjust-design.md "화면"). 지금 제안의 단가·납품희망일을 미리 채운다 */
export function AdjustDialog({ item, onClose, onAdjusted, onStale }: Props) {
  const [today] = useState(() => todayInSeoul());
  const listedPrice = item.salesUnitPrice ?? item.orderUnitPrice;
  const currentDate = toDateInput(item.reqDeliDate);
  const form = useForm<AdjustFormInput, unknown, AdjustFormOutput>({
    resolver: zodResolver(
      adjustSchema({
        listedPrice,
        quantity: item.orderQuantity,
        today,
        currentPrice: item.orderUnitPrice,
        currentDate,
        low: item.adjustLow,
        high: item.adjustHigh,
      }),
    ),
    mode: "onTouched",
    reValidateMode: "onChange",
    defaultValues: { orderUnitPrice: String(item.orderUnitPrice), reqDeliDate: currentDate },
  });
  const {
    handleSubmit,
    setError,
    formState: { isValid, isSubmitting },
  } = form;
  const [formError, setFormError] = useState<string | null>(null);
  // "바뀐 것이 없다"는 두 칸을 함께 보는 검사라, 한 칸을 바꾸면 이미 건드린 단가 칸의 오류도 다시 판정한다
  const [price, date] = useWatch({ control: form.control, name: ["orderUnitPrice", "reqDeliDate"] });
  const { trigger, getFieldState } = form;
  useEffect(() => {
    if (getFieldState("orderUnitPrice").isTouched) void trigger("orderUnitPrice");
  }, [price, date, trigger, getFieldState]);
  // 안 건드린 칸의 오류는 안 보이므로, 버튼이 꺼진 이유를 따로 적는다
  const pastDate = date !== "" && date < today;
  // 단가 허용 범위 안내 (서버가 내려 준 양 끝 제외 경계). 사이에 정수가 없으면 날짜만 조정하라고 알린다
  const { adjustLow: low, adjustHigh: high } = item;
  const rangeText =
    low === null && high === null ? null : low !== null && high !== null && high - low <= 1 ? t.rangeEmptyHint : t.rangeHint(low, high);

  // 상대가 직전 제안에서 무엇을 바꿨는지
  const changed = quoteChanges(item);

  const submit = handleSubmit(async (values) => {
    setFormError(null);
    const result = await tradesApi.adjust(item.tradeId, { ...values, adjustCount: item.adjustCount });
    if (result.ok) {
      onAdjusted(result.data);
      return;
    }
    if (result.code === "TRADE_NOT_PENDING" || result.code === "TRADE_NOT_FOUND" || result.code === "FORBIDDEN") {
      onStale(trade.errors[result.code] ?? result.message);
      return;
    }
    setFormError(applyServerError(result, setError, ["orderUnitPrice", "reqDeliDate"], trade.errors));
  });

  return (
    <Dialog open onOpenChange={(open) => !open && onClose()}>
      <DialogContent className="max-w-md flex flex-col gap-4">
        <div className="flex flex-col gap-1">
          <DialogTitle>{t.title}</DialogTitle>
          <DialogDescription className="text-[13px]">{t.remaining(MAX_ADJUST - item.adjustCount)}</DialogDescription>
        </div>
        <FormProvider {...form}>
          <form onSubmit={(e) => void submit(e)} noValidate className="flex flex-col gap-3">
            <FormError message={formError} />
            <div className="flex flex-col gap-0.5">
              <p className="text-[14px] font-bold text-ink wrap-break-word">{item.prodName}</p>
              <p className="text-[12px] text-ink-2 font-mono tabular-nums">
                {trade.quote.listedPrice} {formatPrice(listedPrice)} · {trade.quote.orderQuantity} {item.orderQuantity.toLocaleString("ko-KR")}
              </p>
              {changed.price !== null && (
                <p className="text-[13px] text-ink">{t.changed(t.orderUnitPrice, formatPrice(changed.price), formatPrice(item.orderUnitPrice))}</p>
              )}
              {changed.date !== null && <p className="text-[13px] text-ink">{t.changed(t.reqDeliDate, toDateInput(changed.date), item.reqDeliDate ? toDateInput(item.reqDeliDate) : "-")}</p>}
            </div>
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
              <FormField<AdjustFormInput>
                name="orderUnitPrice"
                label={t.orderUnitPrice}
                inputMode="numeric"
                maxLength={10}
                className="font-mono tabular-nums"
              />
              <FormField<AdjustFormInput> name="reqDeliDate" label={t.reqDeliDate} type="date" min={today} />
            </div>
            {rangeText && <p className="text-[12px] text-ink-2">{rangeText}</p>}
            <p className={pastDate ? "text-[12px] text-down" : "text-[12px] text-ink-2"}>{pastDate ? t.pastDate : t.hint}</p>
            <div className="flex gap-2">
              <button type="button" onClick={onClose} className="h-11 flex-1 rounded-md border border-line text-[15px] font-medium text-ink-2 hover:bg-bg">
                {t.cancel}
              </button>
              <div className="flex-1">
                <SubmitButton label={t.submit} disabled={!isValid} submitting={isSubmitting} />
              </div>
            </div>
          </form>
        </FormProvider>
      </DialogContent>
    </Dialog>
  );
}
