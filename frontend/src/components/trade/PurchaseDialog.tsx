"use client";

import Link from "next/link";
import { usePathname } from "next/navigation";
import { useEffect, useState } from "react";
import { FormProvider, useForm, useWatch } from "react-hook-form";
import { zodResolver } from "@hookform/resolvers/zod";
import { FormField } from "@/components/auth/FormField";
import { FormError, SubmitButton } from "@/components/auth/FormStatus";
import { Dialog, DialogContent, DialogDescription, DialogTitle } from "@/components/ui/dialog";
import { authApi } from "@/lib/api/auth";
import { listingsApi } from "@/lib/api/listings";
import { randomUUID } from "@/lib/uuid";
import { tradesApi } from "@/lib/api/trades";
import { formatPrice } from "@/lib/format";
import { quoteWarning } from "@/lib/quoteWarning";
import { useTileOpen } from "@/components/common/TileWorkspaceContext";
import { applyServerError } from "@/lib/form";
import { isAuthLost, purchaseBlockReason } from "@/lib/listingDetail";
import { todayInSeoul } from "@/lib/listingForm";
import { isInt } from "@/lib/validation/listing";
import { orderAmount, purchaseSchema, type PurchaseFormInput, type PurchaseFormOutput } from "@/lib/validation/trade";
import { trade } from "@/messages/trade";
import { UNREACHABLE } from "@/types/api";
import type { ListingDetail } from "@/types/listing";
import type { MyQuote, Trade } from "@/types/trade";

const t = trade.purchase;
const FIELDS = ["orderQuantity", "reqDeliDate", "remarks"] as const;

interface Props {
  sellerId: string;
  regDate: string;
  open: boolean;
  onOpenChange: (open: boolean) => void;
  /** 요청 성공 — 모달은 이미 닫혔다. 부모가 결과 안내를 띄운다 */
  onPurchased: (created: Trade) => void;
  /** 수락된 견적에서 [구매]: 그 거래ID. 있으면 새 거래를 만들지 않고 그 견적이 구매요청이 된다 (견적서 한 건 = 한 행) */
  quoteTradeId?: string;
  /** 견적에서 연 모달의 주문량 기본값(견적 수량). 없으면 최소주문량. quoteTradeId 가 있으면 이 수량으로 고정(수정 불가) */
  defaultQuantity?: number;
  /** 수락된 견적의 수락 단가 — 견적에서 연 모달은 매물 단가가 아니라 이 값으로 금액을 보여 준다 (2026-11-02) */
  quoteUnitPrice?: number;
  /** 장바구니에서 연 모달의 기본값(담을 때 입력한 값). 없으면 제공가능일·빈 요청사항 */
  defaultReqDeliDate?: string;
  defaultRemarks?: string;
  /** 장바구니 줄에서 연 모달이면 그 줄의 거래ID — 보내면 그 줄이 구매요청이 된다 (같은 매물이 여러 줄일 수 있다) */
  cartTradeId?: string;
}

/**
 * 구매요청 모달 (스펙 2026-10-15-purchase-design.md "구매 모달"). 상세·검색 결과가 같이 쓴다.
 * 열 때마다 매물을 다시 읽는다 — 검색 결과엔 최소주문량·주문단위가 없고, 재고는 최신이어야 해서.
 */
export function PurchaseDialog({ sellerId, regDate, open, onOpenChange, onPurchased, quoteTradeId, defaultQuantity, quoteUnitPrice, defaultReqDeliDate, defaultRemarks, cartTradeId }: Props) {
  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      {/* 3분할 아래 칸(iframe)은 창 높이의 절반도 안 된다 — 낮은 칸에선 여백을 줄이고, 그래도 넘치면 모달 안에서 스크롤 (dialog.tsx max-h) */}
      <DialogContent className="max-w-md flex flex-col gap-4 [@media(max-height:640px)]:gap-3 [@media(max-height:640px)]:p-4">
        <div className="flex flex-col gap-1">
          <DialogTitle>{t.title}</DialogTitle>
          <DialogDescription className="text-[13px]">{t.desc}</DialogDescription>
        </div>
        {/* 닫으면 내용을 버려 다음에 열 때 새로 읽고, Idempotency-Key 도 새로 만든다 */}
        {open && (
          <PurchaseBody
            sellerId={sellerId}
            regDate={regDate}
            quoteTradeId={quoteTradeId}
            defaultQuantity={defaultQuantity}
            quoteUnitPrice={quoteUnitPrice}
            defaultReqDeliDate={defaultReqDeliDate}
            defaultRemarks={defaultRemarks}
            cartTradeId={cartTradeId}
            onClose={() => onOpenChange(false)}
            onPurchased={onPurchased}
          />
        )}
      </DialogContent>
    </Dialog>
  );
}

type Load =
  | { kind: "loading" }
  | { kind: "error" }
  | { kind: "ready"; detail: ListingDetail; meId: string | null; anonymous: boolean; version: number; myQuote: MyQuote | null };

function PurchaseBody({ sellerId, regDate, quoteTradeId, defaultQuantity, quoteUnitPrice, defaultReqDeliDate, defaultRemarks, cartTradeId, onClose, onPurchased }: Omit<Props, "open" | "onOpenChange"> & { onClose: () => void }) {
  const [load, setLoad] = useState<Load>({ kind: "loading" });
  const pathname = usePathname();
  const [notice, setNotice] = useState<string | null>(null);
  // 올리면 다시 읽는다 (다시 시도·재고 부족 뒤)
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    let alive = true;
    // 로그인 사용자도 함께 — 검색 결과에서 열면 상세처럼 미리 막을 정보(내 매물·비로그인)가 없어서
    // 직접 구매면 이 매물에 내 견적이 있는지도 — 조회가 실패해도(비로그인 등) 안내만 없고 구매는 된다. 수락된 견적에서 연 [구매]는 묻지 않는다
    const quoteCheck = quoteTradeId ? Promise.resolve(null) : tradesApi.myQuote(sellerId, regDate);
    void Promise.all([listingsApi.get(sellerId, regDate), authApi.me(), quoteCheck]).then(([res, me, quote]) => {
      if (!alive) return;
      setLoad((prev) =>
        res.ok
          ? {
              kind: "ready",
              detail: res.data,
              meId: me.ok ? me.data.id : null,
              anonymous: !me.ok && isAuthLost(me.code),
              version: prev.kind === "ready" ? prev.version + 1 : 0,
              myQuote: quote?.ok ? (quote.data ?? null) : null,
            }
          : { kind: "error" },
      );
    });
    return () => {
      alive = false;
    };
  }, [sellerId, regDate, quoteTradeId, attempt]);

  if (load.kind === "loading") {
    return (
      <p className="py-8 text-center text-[13px] text-ink-2" aria-busy="true">
        {t.loading}
      </p>
    );
  }
  if (load.kind === "error") {
    return (
      <div className="py-6 flex flex-col items-center gap-3">
        <p className="text-[14px] text-ink">{t.loadFailed}</p>
        <button
          type="button"
          onClick={() => {
            setLoad({ kind: "loading" });
            setAttempt((n) => n + 1);
          }}
          className="h-8.5 px-4 rounded-md border border-primary text-primary text-sm font-medium hover:bg-primary-soft"
        >
          {t.retry}
        </button>
      </div>
    );
  }
  // 상세의 [구매] 버튼과 같은 규칙(purchaseBlockReason). 로그인 여부를 모르면(확인 실패) 폼을 열고 서버 401 에 맡긴다
  const block = purchaseBlockReason(load.detail, load.meId, cartTradeId !== undefined ? (defaultQuantity ?? 0) : 0, quoteTradeId !== undefined);
  if (block === "login" && load.anonymous) {
    return (
      <div className="py-4 flex flex-col items-center gap-3 text-center">
        <p className="text-[14px] text-ink">{t.loginRequired}</p>
        <Link href={`/login?next=${encodeURIComponent(pathname)}`} className="h-9 px-5 inline-flex items-center rounded-md bg-primary text-white text-sm font-bold">
          {t.toLogin}
        </Link>
      </div>
    );
  }
  if (block !== null && block !== "login") {
    return (
      <div className="py-4 flex flex-col items-center gap-3 text-center">
        <p role="alert" className="text-[14px] text-ink">
          {t.blocked[block]}
        </p>
        <button type="button" onClick={onClose} className="h-9 px-5 rounded-md border border-line text-sm font-medium text-ink-2 hover:bg-bg">
          {t.cancel}
        </button>
      </div>
    );
  }
  return (
    <PurchaseForm
      // 재고 부족(409)으로 다시 읽으면 새 재고 기준의 검증으로 폼을 새로 만든다
      key={load.version}
      detail={load.detail}
      warning={quoteWarning(load.myQuote)}
      quoteTradeId={quoteTradeId}
      defaultQuantity={defaultQuantity}
      quoteUnitPrice={quoteUnitPrice}
      defaultReqDeliDate={defaultReqDeliDate}
      defaultRemarks={defaultRemarks}
      cartTradeId={cartTradeId}
      notice={notice}
      onStockChanged={() => {
        setNotice(t.stockRefreshed);
        setAttempt((n) => n + 1);
      }}
      onPriceChanged={() => {
        // 판매자가 단가를 바꿨다 — 새 단가로 폼을 다시 만들어 다시 확인하게 한다 (재고 부족 때와 같은 방식)
        setNotice(t.priceRefreshed);
        setAttempt((n) => n + 1);
      }}
      onClose={onClose}
      onPurchased={onPurchased}
    />
  );
}

interface FormProps {
  detail: ListingDetail;
  /** 이 매물에 내 대기·수락 견적이 있으면 그 안내 — 첫 [구매요청]은 보내지 않고 안내를 보인다 */
  warning: ReturnType<typeof quoteWarning>;
  quoteTradeId?: string;
  defaultQuantity?: number;
  quoteUnitPrice?: number;
  defaultReqDeliDate?: string;
  defaultRemarks?: string;
  cartTradeId?: string;
  notice: string | null;
  onStockChanged: () => void;
  onPriceChanged: () => void;
  onClose: () => void;
  onPurchased: (created: Trade) => void;
}

function PurchaseForm({ detail, warning, quoteTradeId, defaultQuantity, quoteUnitPrice, defaultReqDeliDate, defaultRemarks, cartTradeId, notice, onStockChanged, onPriceChanged, onClose, onPurchased }: FormProps) {
  // 날짜 기준·중복 방지 키는 폼을 연 동안 고정
  const [today] = useState(() => todayInSeoul());
  const [idempotencyKey] = useState(() => randomUUID());
  // 수락된 견적: 수량은 수락 때 이미 묶였다 — 남은 재고·최소주문량·주문단위로 다시 막지 않고, 수락된 수량·단가 그대로 (2026-11-02)
  const quoteFixed = quoteTradeId !== undefined && defaultQuantity !== undefined;
  // 장바구니 줄에서 연 모달이면 그 줄이 이미 묶은 수량도 쓸 수 있다 (서버도 줄 수량을 재고에 더해 본다) — 전량을 담은 줄도 구매할 수 있게
  const heldByCartRow = cartTradeId !== undefined ? (defaultQuantity ?? 0) : 0;
  const usableStock = (detail.stockQuantity ?? 0) + heldByCartRow;
  const unitPrice = quoteFixed && quoteUnitPrice !== undefined ? quoteUnitPrice : detail.salesUnitPrice;
  const form = useForm<PurchaseFormInput, unknown, PurchaseFormOutput>({
    resolver: zodResolver(
      purchaseSchema({
        stock: quoteFixed ? defaultQuantity : usableStock,
        minOrder: quoteFixed ? 1 : detail.minOrderQuantity,
        unit: quoteFixed ? 1 : detail.orderUnit,
        unitPrice,
        today,
      }),
    ),
    mode: "onTouched",
    reValidateMode: "onChange",
    defaultValues: {
      orderQuantity: String(defaultQuantity ?? detail.minOrderQuantity),
      reqDeliDate: defaultReqDeliDate ?? detail.deliveryDate ?? "",
      remarks: defaultRemarks ?? "",
    },
  });
  const {
    control,
    handleSubmit,
    setError,
    formState: { isValid, isSubmitting },
  } = form;
  const [formError, setFormError] = useState<string | null>(null);
  const [unreachable, setUnreachable] = useState(false);
  // 견적 안내를 보여 줬는지 — 보여 준 뒤 한 번 더 누르면 보낸다 (모달 위에 모달을 겹치지 않는다)
  const [asked, setAsked] = useState(false);
  // 두 번 클릭·Enter 연타가 안내를 읽기도 전에 보내지 않게, 안내를 띄우고 잠깐 뒤에야 보낼 수 있다 (그동안 버튼 비활성)
  const [armed, setArmed] = useState(false);
  useEffect(() => {
    if (!asked) return;
    const id = setTimeout(() => setArmed(true), 800);
    return () => clearTimeout(id);
  }, [asked]);
  const openTile = useTileOpen();
  const quantity = useWatch({ control, name: "orderQuantity" });
  const amount = isInt(quantity) ? orderAmount(unitPrice, Number(quantity)) : null;

  const submit = handleSubmit(async (values) => {
    if (warning && !armed) {
      setAsked(true);
      return;
    }
    setFormError(null);
    setUnreachable(false);
    const fields = {
      orderQuantity: values.orderQuantity,
      reqDeliDate: values.reqDeliDate,
      ...(values.remarks ? { remarks: values.remarks } : {}),
    };
    const result = quoteTradeId
      ? await tradesApi.purchaseQuote(quoteTradeId, fields)
      // seenUnitPrice = 이 모달에 보이는 매물 단가. 그사이 판매자가 바꿨으면 서버가 409 로 거절한다
      : await tradesApi.create({ sellerId: detail.userId, regDate: detail.regDate, ...fields, seenUnitPrice: detail.salesUnitPrice, ...(cartTradeId ? { cartTradeId } : {}) }, idempotencyKey);
    if (result.ok) {
      onClose();
      onPurchased(result.data);
      return;
    }
    if (result.code === "TRADE_OUT_OF_STOCK") {
      onStockChanged();
      return;
    }
    if (result.code === "TRADE_PRICE_CHANGED") {
      onPriceChanged();
      return;
    }
    setUnreachable(result.code === UNREACHABLE);
    setFormError(applyServerError(result, setError, FIELDS, trade.errors));
  });

  const info: [string, string][] = quoteFixed
    ? [
        [t.unitPrice, formatPrice(unitPrice)],
        [t.provDate, detail.deliveryDate ?? t.none],
      ]
    : [
        [t.unitPrice, formatPrice(detail.salesUnitPrice)],
        [t.stock, t.count(usableStock)],
        [t.minOrder, t.count(detail.minOrderQuantity)],
        [t.unit, t.count(detail.orderUnit)],
        [t.provDate, detail.deliveryDate ?? t.none],
      ];

  return (
    <FormProvider {...form}>
      <form onSubmit={(e) => void submit(e)} noValidate className="flex flex-col gap-4 [@media(max-height:640px)]:gap-3">
        {notice && (
          <p role="status" className="text-[13px] text-ink-2">
            {notice}
          </p>
        )}
        <FormError message={formError} onRetry={unreachable && !isSubmitting ? () => void submit() : undefined} />
        <div className="flex flex-col gap-0.5">
          <p className="text-[15px] font-bold text-ink wrap-break-word">{detail.prodName}</p>
          {/* 폭이 되면 2열(라벨·값 ×2) — 세로 5줄을 3줄로 줄여 낮은 칸에서도 입력 칸이 보이게 */}
          <dl className="grid grid-cols-[auto_1fr] sm:grid-cols-[auto_1fr_auto_1fr] gap-x-3 gap-y-0.5 text-[13px]">
            {info.map(([label, value]) => (
              <div key={label} className="contents">
                <dt className="text-ink-3">{label}</dt>
                <dd className="text-ink font-mono tabular-nums">{value}</dd>
              </div>
            ))}
          </dl>
        </div>
        <div className="grid grid-cols-1 sm:grid-cols-2 gap-4 [@media(max-height:640px)]:gap-3">
          <FormField<PurchaseFormInput>
            name="orderQuantity"
            label={t.orderQuantity}
            inputMode="numeric"
            maxLength={6}
            className="font-mono tabular-nums"
            readOnly={quoteFixed}
            // 라벨 옆(hint)에 긴 안내를 두면 라벨이 두 줄이 되어 옆 칸(납품희망일)과 입력 칸 높이가 어긋난다 — 입력 아래(note)에 둔다
            note={quoteFixed ? <span className="text-ink-3">{trade.list.quoteFixedHint}</span> : undefined}
          />
          <FormField<PurchaseFormInput>
            name="reqDeliDate"
            label={t.reqDeliDate}
            // 수락된 견적은 견적 때 보낸 날짜가 기본값이라 "기본값은 납기일" 안내가 맞지 않는다
            hint={detail.deliveryDate && !quoteFixed ? t.reqDeliDateHint : undefined}
            type="date"
            min={today}
          />
        </div>
        <FormField<PurchaseFormInput> name="remarks" label={t.remarks} placeholder={t.remarksPlaceholder} />
        <p className="flex items-baseline justify-between text-[14px]">
          <span className="text-ink-2">{t.amount}</span>
          <span className="font-bold font-mono tabular-nums text-ink" aria-live="polite">
            {amount === null ? "-" : formatPrice(amount)}
          </span>
        </p>
        {warning && asked && (
          <div role="alert" className="flex flex-col gap-1 rounded-md border border-line bg-bg px-3 py-2 text-[13px] text-ink">
            <p>{warning.message}</p>
            {warning.toQuotePurchase && (
              <button
                type="button"
                onClick={() => {
                  onClose();
                  openTile("/my/activity?tab=purchases", false);
                }}
                className="self-start text-primary font-medium hover:underline"
              >
                {t.toQuotePurchase}
              </button>
            )}
          </div>
        )}
        <div className="flex gap-2">
          <button
            type="button"
            onClick={onClose}
            className="h-11 flex-1 rounded-md border border-line text-[15px] font-medium text-ink-2 hover:bg-bg"
          >
            {t.cancel}
          </button>
          <div className="flex-1">
            <SubmitButton label={warning && asked ? t.buyAnyway : t.submit} disabled={!isValid || (asked && !armed)} submitting={isSubmitting} />
          </div>
        </div>
      </form>
    </FormProvider>
  );
}
