import type { ReactNode } from "react";
import { formatPrice } from "@/lib/format";
import { isFreeShare } from "@/lib/freeShare";
import { listing } from "@/messages/listing";

/** 무료나눔 배지 — 홈 판매·구매 배지와 같은 규격(높이 20, radius 5, 11/700), green 채움 (이슈 44) */
export function FreeShareBadge() {
  return (
    <span className="inline-flex items-center h-5 px-1.5 rounded-[5px] bg-green text-white text-[11px] font-bold whitespace-nowrap font-sans">
      {listing.freeShare}
    </span>
  );
}

/** 가격 자리: 0원이면 배지, 아니면 숫자 (formatPrice 와 같은 표기) */
export function priceOrBadge(price: number | null): ReactNode {
  return isFreeShare(price) ? <FreeShareBadge /> : formatPrice(price);
}
