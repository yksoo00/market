import { displayDate } from "@/lib/date";
import { PROD_STATES, USED_STATE } from "@/lib/validation/listing";
import type { ListingDetail, ListingUpdateRequest } from "@/types/listing";

type ProdState = (typeof PROD_STATES)[number];

/**
 * DB 에 저장된 상품상태 → 드롭다운 값. 목록 값이면 그대로. 2026-11-30 이전 값은 서버 마이그레이션(V202611301200)과 같은 규칙
 * (신품 → 단순 개봉, 신품대비 … → 중고). 그 밖("양호"·"new" 등)은 빈 값 — 사용자가 다시 고르게 한다.
 */
export function prodStateFromStored(stored: string): ProdState | "" {
  const listed = PROD_STATES.find((s) => s === stored);
  if (listed) return listed;
  if (stored === "신품") return "단순 개봉";
  return stored.startsWith("신품대비") ? USED_STATE : "";
}

/** 수정 폼의 입력 상태. 숫자 칸은 문자열(빈 칸 = 미입력), 파일 칸은 업로드 키("" = 없음) */
export interface ListingEditValues {
  // 상품 칸 (2026-11-02 행 안 수정 폐지로 수정 화면이 맡는다).
  prodName: string;
  prodBrand: string;
  prodNo: string;
  prodState: string;
  /** YYYY-MM-DD */
  makeDate: string;
  usePeriod: string;
  salesUnitPrice: string;
  salesQuantity: string;
  stockQuantity: string;
  minOrderQuantity: string;
  orderUnit: string;
  deliveryDate: string;
  description: string;
  photos: string[];
  listingDataSheet: string;
  replaceProd: string;
  /** 일수. "" = 보증 없음 */
  warrantyPeriod: string;
  warrantyCoverage: string;
  testReport: string;
  certificateOfAuthen: string;
}

const str = (n: number | null) => (n === null ? "" : String(n));

export function editInitialValues(d: ListingDetail): ListingEditValues {
  return {
    prodName: d.prodName,
    prodBrand: d.prodBrand,
    prodNo: d.prodNo ?? "",
    prodState: prodStateFromStored(d.prodState),
    makeDate: d.makeDate ? displayDate(d.makeDate) : "",
    usePeriod: str(d.usePeriod),
    salesUnitPrice: str(d.salesUnitPrice),
    salesQuantity: str(d.salesQuantity),
    stockQuantity: str(d.stockQuantity),
    minOrderQuantity: str(d.minOrderQuantity),
    orderUnit: str(d.orderUnit),
    deliveryDate: d.deliveryDate ?? "",
    description: d.description ?? "",
    photos: [...d.photos],
    listingDataSheet: d.listingDataSheet ?? "",
    replaceProd: d.replaceProd ?? "",
    // 0 은 "없음"이라 빈 칸으로
    warrantyPeriod: d.warrantyPeriod ? String(d.warrantyPeriod) : "",
    warrantyCoverage: d.warrantyCoverage ?? "",
    testReport: d.testReport ?? "",
    certificateOfAuthen: d.certificateOfAuthen ?? "",
  };
}

const numberFields = ["salesUnitPrice", "salesQuantity", "stockQuantity", "minOrderQuantity", "orderUnit"] as const;
const textFields = ["prodState", "deliveryDate", "description", "listingDataSheet", "warrantyCoverage", "testReport", "certificateOfAuthen"] as const;
// 앞뒤 공백은 잘라 비교·전송한다 (폼이 잘라 보내므로 공백만 바꾼 걸 바뀜으로 보면 [저장]이 켜지는데 보낼 게 없다). 지운 칸은 ""
const productFields = ["prodName", "prodBrand", "prodNo"] as const;

/**
 * 처음 값과 달라진 칸만 PATCH 요청으로. 안 바뀐 칸은 키를 생략한다(서버는 null·생략 = 안 바꿈).
 * 그래서 상태를 안 건드리면 옛 형식 값이 DB 에 그대로 남고, 지운 칸(납기일·설명·데이터시트)은 ""(비우기)로 간다.
 * current 는 검증을 통과한 값이다 (숫자 칸은 숫자 문자열).
 */
export function diffToUpdateRequest(initial: ListingEditValues, current: ListingEditValues): ListingUpdateRequest {
  const req: ListingUpdateRequest = {};
  for (const key of numberFields) {
    if (initial[key] !== current[key]) req[key] = Number(current[key]);
  }
  // 재고는 구매·취소로 계속 바뀌는 값이라 "이 값에서 고친다"를 같이 보낸다 — 서버가 지금 재고와 다르면 거절한다. 처음 재고가 비어 있던 옛 매물은 보낼 값이 없다
  if (req.stockQuantity !== undefined && initial.stockQuantity !== "") req.seenStockQuantity = Number(initial.stockQuantity);
  // 설명은 폼이 앞뒤 공백을 잘라 보내므로(zod trim) 같은 기준으로 비교한다 — 공백만 바꾼 걸 "바뀜"으로 보면 [저장]이 켜지는데 보낼 게 없다
  const trimmed = { ...current, description: current.description.trim() };
  for (const key of textFields) {
    const before = key === "description" ? initial.description.trim() : initial[key];
    if (before !== trimmed[key]) req[key] = trimmed[key];
  }
  for (const key of productFields) {
    const now = current[key].trim();
    if (initial[key].trim() !== now) req[key] = now;
  }
  // 서버에서 0 = 보증 없음
  if (initial.warrantyPeriod !== current.warrantyPeriod) req.warrantyPeriod = Number(current.warrantyPeriod || 0);
  // 대체품은 글이라 앞뒤 공백을 잘라 비교·전송 (공백만 넣어 "있음"이 되지 않게)
  if (initial.replaceProd.trim() !== current.replaceProd.trim()) req.replaceProd = current.replaceProd.trim();
  if (initial.makeDate !== current.makeDate) req.makeDate = current.makeDate.replaceAll("-", "");
  // 중고가 아니면 보내지 않는다 (서버가 비운다)
  if (current.prodState === USED_STATE && initial.usePeriod !== current.usePeriod) req.usePeriod = Number(current.usePeriod);
  // 배열은 순서도 비교 — 첫 장이 대표 사진이다
  if (initial.photos.join("|") !== current.photos.join("|")) req.photos = [...current.photos];
  return req;
}
