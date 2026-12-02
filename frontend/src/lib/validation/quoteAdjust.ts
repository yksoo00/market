import { z } from "zod";
import { isInt } from "@/lib/validation/listing";
import { MAX_INT, reqDeliDateField } from "@/lib/validation/trade";
import { trade } from "@/messages/trade";

// 견적 조정 창. 규칙은 서버 TradeService.adjust 와 같다 (docs/security.md "입력 검증 > 견적")
const q = trade.quote.validation;

/** API 의 yyyyMMdd 를 날짜 칸 값(yyyy-MM-dd)으로. 그 밖의 값은 그대로 */
export const toDateInput = (value: string | null) => (value ?? "").replace(/^(\d{4})(\d{2})(\d{2})$/, "$1-$2-$3");

export interface AdjustLimits {
  /** 거래의 등록단가 = 상한 */
  listedPrice: number;
  quantity: number;
  /** 한국 날짜 YYYY-MM-DD */
  today: string;
  /** 지금 제안의 단가·납품희망일(YYYY-MM-DD) — 둘 다 그대로면 보낼 수 없다 */
  currentPrice: number;
  currentDate: string;
  /** 단가 허용 범위의 제외 경계(양 끝 제외) — 서버가 내려 준 값. null 이면 그쪽은 제한 없음 (2026-12-02) */
  low: number | null;
  high: number | null;
}

export function adjustSchema(l: AdjustLimits) {
  return z
    .object({
      orderUnitPrice: z
        .string()
        .min(1, q.priceRequired)
        .refine((s) => isInt(s), q.priceFormat)
        .transform(Number)
        .refine((n) => n >= 1 && n <= l.listedPrice, q.priceRange(l.listedPrice))
        .refine((n) => n * l.quantity <= MAX_INT, trade.validation.amountMax),
      reqDeliDate: reqDeliDateField(l.today),
    })
    .superRefine((v, ctx) => {
      if (v.orderUnitPrice === l.currentPrice && v.reqDeliDate === l.currentDate) {
        ctx.addIssue({ code: "custom", path: ["orderUnitPrice"], message: trade.adjust.validation.unchanged });
        return;
      }
      // 단가를 바꾸는 조정은 내 직전 제안과 상대 직전 제안 사이(양 끝 제외). 단가는 그대로 두고 날짜만 바꾸면 범위가 없다. 서버 QuoteRange 와 같은 규칙
      if (v.orderUnitPrice !== l.currentPrice && (l.low !== null || l.high !== null)) {
        if (l.low !== null && l.high !== null && l.high - l.low <= 1) {
          ctx.addIssue({ code: "custom", path: ["orderUnitPrice"], message: trade.adjust.validation.rangeEmpty });
        } else if ((l.low !== null && v.orderUnitPrice <= l.low) || (l.high !== null && v.orderUnitPrice >= l.high)) {
          ctx.addIssue({ code: "custom", path: ["orderUnitPrice"], message: trade.adjust.validation.range(l.low, l.high) });
        }
      }
    });
}

export type AdjustFormInput = z.input<ReturnType<typeof adjustSchema>>;
export type AdjustFormOutput = z.output<ReturnType<typeof adjustSchema>>;
