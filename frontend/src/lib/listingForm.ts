import type { ListingCreateRequest } from "@/types/listing";
import { USED_STATE, type ListingFormOutput } from "@/lib/validation/listing";

// 거래종류는 "등록" 고정 (사용자 결정, decisions.md 2026-10-02 거래종류 "등록" 고정)
const TRADE_TYPE = "등록";

const seoulDate = new Intl.DateTimeFormat("en-CA", { timeZone: "Asia/Seoul" });

/** 한국 날짜 YYYY-MM-DD. 백엔드도 납기일 범위를 한국 날짜로 본다 */
export function todayInSeoul(now: Date = new Date()): string {
  return seoulDate.format(now);
}

/**
 * 검증을 통과한 폼 값 → 등록 요청. 비운 선택 칸은 키를 빼서 서버 기본값을 쓰게 한다.
 * 마스터를 골랐으면 prodId 만 보낸다 — 상품 칸은 서버가 마스터 값을 쓰고 요청의 것은 무시한다
 */
export function toCreateRequest(v: ListingFormOutput): ListingCreateRequest {
  const picked = v.prodId !== "";
  const req: ListingCreateRequest = {
    ...(picked ? { prodId: v.prodId } : { categoryCode: v.categoryCode, prodName: v.prodName, prodBrand: v.prodBrand }),
    tradeType: TRADE_TYPE,
    prodState: v.prodState,
    salesUnitPrice: v.salesUnitPrice,
    salesQuantity: v.salesQuantity,
  };
  const optional: Partial<ListingCreateRequest> = {
    makeDate: v.makeDate ? v.makeDate.replaceAll("-", "") : undefined,
    usePeriod: v.prodState === USED_STATE ? Number(v.usePeriod) : undefined,
    prodNo: picked ? undefined : v.prodNo,
    prodSpecInfo: picked ? undefined : v.prodSpecInfo,
    prodClassNo: picked ? undefined : v.prodClassNo,
    prodUsefulLife: picked ? undefined : v.prodUsefulLife,
    warrantyMethod: picked ? undefined : v.warrantyMethod,
    // 대체품은 마스터를 골라도 판매자가 고친 값을 이 매물에 저장한다
    replaceProd: v.replaceProd || undefined,
    warrantyPeriod: v.warrantyPeriod ? Number(v.warrantyPeriod) : undefined,
    warrantyCoverage: v.warrantyCoverage || undefined,
    testReport: v.testReport || undefined,
    certificateOfAuthen: v.certificateOfAuthen || undefined,
    minOrderQuantity: v.minOrderQuantity,
    orderUnit: v.orderUnit,
    deliveryDate: v.deliveryDate,
    description: v.description,
    photos: v.photos.length > 0 ? v.photos : undefined,
    listingDataSheet: v.listingDataSheet,
  };
  for (const [key, value] of Object.entries(optional)) {
    if (value !== undefined) Object.assign(req, { [key]: value });
  }
  return req;
}
