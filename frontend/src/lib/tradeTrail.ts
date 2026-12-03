// 거래 진행 내역 표시 (계획 2026-12-03-trade-trail-view.md)
import type { TradeTrailLine } from "@/types/trade";
import { formatInquiryTime } from "./inquiryFormat";

/** 거래이력의 시각은 UTC yyyyMMddHHmmss — 한국 시각 "2026-12-03 10:02" 로 */
export function formatTrailTime(at: string): string {
  const m = /^(\d{4})(\d{2})(\d{2})(\d{2})(\d{2})(\d{2})$/.exec(at);
  return m ? formatInquiryTime(`${m[1]}-${m[2]}-${m[3]}T${m[4]}:${m[5]}:${m[6]}Z`) : at;
}

const digits = (date: string | null) => (date ?? "").replace(/-/g, "");

/** 줄마다 직전 줄과 달라진 값의 직전 값 (같으면 null) */
export function withChanges(lines: TradeTrailLine[]) {
  return lines.map((line, i) => {
    const before = i === 0 ? null : lines[i - 1];
    return {
      ...line,
      previousPrice: before && before.unitPrice !== line.unitPrice ? before.unitPrice : null,
      previousDate: before && digits(before.reqDeliDate) !== digits(line.reqDeliDate) ? before.reqDeliDate : null,
    };
  });
}

/** 단가나 납품희망일이 바뀐 마지막 줄 (없으면 null) — 모달 맨 위 "최근 변경" */
export function lastChange(lines: TradeTrailLine[]) {
  return withChanges(lines).findLast((line) => line.previousPrice !== null || line.previousDate !== null) ?? null;
}
