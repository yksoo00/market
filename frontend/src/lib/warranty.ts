// 보증기간·불량지원 (2026-11-30 일 단위 입력). 수치는 서버 ListingService 와 같다
export const MIN_WARRANTY_DAYS = 14;
export const MAX_WARRANTY_DAYS = 1080;

/** 불량지원 드롭다운 값. "" = 없음 */
export const WARRANTY_COVERAGES = ["", "대체", "환불"] as const;

/** 빈 칸(보증 없음)이거나 14~1080 의 정수 */
export const isWarrantyInput = (s: string): boolean =>
  s === "" || (/^\d+$/.test(s) && Number(s) >= MIN_WARRANTY_DAYS && Number(s) <= MAX_WARRANTY_DAYS);

/** yyyyMMddHHmmss(UTC) → 한국 날짜 YYYY-MM-DD */
export function koreanDateOf(utc: string): string {
  const n = (from: number, to: number) => Number(utc.slice(from, to));
  const at = Date.UTC(n(0, 4), n(4, 6) - 1, n(6, 8), n(8, 10), n(10, 12), n(12, 14));
  // 한국은 UTC+9 고정(서머타임 없음)
  return new Date(at + 9 * 60 * 60 * 1000).toISOString().slice(0, 10);
}

/** 기준일(YYYY-MM-DD) + 일수 = 보증 끝나는 날. 서버 Listing.warrantyUntil(등록일 + 일수)과 같은 계산 */
export function warrantyEndDate(base: string, days: number): string {
  const [y, m, d] = base.split("-").map(Number);
  return new Date(Date.UTC(y!, m! - 1, d! + days)).toISOString().slice(0, 10);
}
