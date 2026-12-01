import { z } from "zod";
import { isValidDate } from "@/lib/search";
import { isWarrantyInput } from "@/lib/warranty";
import { listing } from "@/messages/listing";

// 매물 등록 폼. 수치는 docs/security.md "입력 검증 > 매물"이 원본이고 백엔드 ListingCreateRequest 와 같다.
// 칸은 문자열로 받고(빈 칸 = 미입력) 출력에서 숫자·undefined 로 바꾼다 (searchFilter 와 같은 방식).
const v = listing.validation;

export const MAX_PRICE = 1_000_000_000;
export const MAX_QUANTITY = 100_000;
export const MAX_PHOTOS = 4;
/** 새로 쓰는 대체품 글. 상품마스터 대체상품명 칸과 같다 (서버 ListingCreateRequest.replaceProd) */
export const MAX_REPLACE_PROD = 40;
export const MAX_DESCRIPTION = 200;

/** 상품상태 드롭다운 값 = 저장 값. 백엔드 ListingCreateRequest.PROD_STATE_PATTERN 과 같은 목록, 좋은 순서 (2026-11-30) */
export const PROD_STATES = ["미개봉", "단순 개봉", "중고"] as const;
/** 사용기간을 받는 유일한 상태 */
export const USED_STATE = "중고";
export const MAX_USE_PERIOD = 600;
export const MIN_MAKE_DATE = "1980-01-01";

const requiredText = (max: number, message: string) => z.string().trim().min(1, v.required).max(max, message);
const optionalText = (max: number, message: string) =>
  z
    .string()
    .trim()
    .max(max, message)
    .transform((s) => (s === "" ? undefined : s));

/** 숫자만(쉼표·부호·소수점·공백 거부). Number("1e3") 같은 우회를 막으려고 정규식으로 본다 */
export const isInt = (s: string) => /^\d+$/.test(s);
const requiredInt = (min: number, max: number, message: string) =>
  z
    .string()
    .min(1, v.required)
    .refine((s) => isInt(s) && Number(s) >= min && Number(s) <= max, message)
    .transform(Number);
const optionalInt = (min: number, max: number, message: string) =>
  z
    .string()
    .refine((s) => s === "" || (isInt(s) && Number(s) >= min && Number(s) <= max), message)
    .transform((s) => (s === "" ? undefined : Number(s)));

/** 보증년수 목록 — 개월 수 3·6·…·60. 백엔드 ListingService.USEFUL_LIFE_MONTHS 와 같은 값 (사용자 결정 2026-10-28) */
export const USEFUL_LIFE_MONTHS = Array.from({ length: 20 }, (_, i) => (i + 1) * 3);

const optionalUsefulLife = z
  .string()
  .refine((s) => s === "" || (isInt(s) && USEFUL_LIFE_MONTHS.includes(Number(s))), v.prodUsefulLife)
  .transform((s) => (s === "" ? undefined : Number(s)));

/**
 * 제조년월일(YYYY-MM-DD, 선택)·사용기간(개월, 중고만 필수)의 칸 사이 규칙. 서버 UsageRules 와 같다. today = 한국 날짜 YYYY-MM-DD.
 * 중고가 아니면 사용기간 칸은 숨겨져 있고 보내지 않으므로 남은 값은 검사하지 않는다
 */
export function refineUsage(d: { prodState: unknown; makeDate: unknown; makeDateIncomplete?: boolean; usePeriod: unknown }, ctx: z.RefinementCtx, today: string) {
  const { makeDate, usePeriod } = d;
  if (d.makeDateIncomplete) {
    ctx.addIssue({ code: "custom", path: ["makeDate"], message: v.makeDate });
  } else if (typeof makeDate === "string" && makeDate !== "") {
    if (!isValidDate(makeDate) || makeDate < MIN_MAKE_DATE || makeDate > today) {
      ctx.addIssue({ code: "custom", path: ["makeDate"], message: v.makeDate });
    }
  }
  if (d.prodState === USED_STATE && typeof usePeriod === "string") {
    if (usePeriod === "") ctx.addIssue({ code: "custom", path: ["usePeriod"], message: v.usePeriodRequired });
    else if (!isInt(usePeriod) || Number(usePeriod) > MAX_USE_PERIOD) ctx.addIssue({ code: "custom", path: ["usePeriod"], message: v.usePeriodRange });
  }
}

// 제공가능일은 정의서 NOT NULL — 등록·수정 모두 필수 (2026-10-27). 서버도 같은 400
export const requiredDate = z.string().min(1, v.required).refine((s) => s === "" || isValidDate(s), v.date);

/** today = 한국 날짜 YYYY-MM-DD (lib/listingForm todayInSeoul). 납기일 범위의 기준 */
export function listingFormSchema(today: string) {
  return z
    .object({
      // 상품마스터에서 고른 상품의 id. 고르면 아래 상품 칸은 마스터 값으로 채워져(읽기 전용) 같은 규칙을 그대로 통과한다
      prodId: z.string(),
      // "1" = 상품 찾기에서 "직접 입력"을 골랐다. 마스터도 직접 입력도 안 고른 처음엔 상품 칸이 잠겨 있다
      manual: z.string(),
      // 고른 마스터의 파일 키(없으면 ""). 올리지 않으면 서버가 이 파일을 쓴다 — 대표 사진 필수 여부와 안내 문구에 쓴다
      masterPhoto: z.string(),
      masterDataSheet: z.string(),
      categoryCode: requiredText(12, v.categoryCode),
      prodName: requiredText(50, v.prodName),
      prodBrand: requiredText(40, v.prodBrand),
      prodNo: optionalText(20, v.prodNo),
      prodSpecInfo: optionalText(100, v.prodSpecInfo),
      prodClassNo: optionalText(20, v.prodClassNo),
      prodUsefulLife: optionalUsefulLife,
      warrantyMethod: optionalText(20, v.warrantyMethod),
      replaceProd: z.string().trim().max(MAX_REPLACE_PROD, v.replaceProd),
      warrantyPeriod: z.string().refine(isWarrantyInput, v.warrantyPeriod),
      warrantyCoverage: z.string(),
      testReport: z.string(),
      certificateOfAuthen: z.string(),
      prodState: z.string().refine((s) => (PROD_STATES as readonly string[]).includes(s), v.prodState),
      makeDate: z.string(),
      makeDateIncomplete: z.boolean().optional(),
      usePeriod: z.string(),
      salesUnitPrice: requiredInt(0, MAX_PRICE, v.salesUnitPrice),
      salesQuantity: requiredInt(1, MAX_QUANTITY, v.salesQuantity),
      minOrderQuantity: optionalInt(1, MAX_QUANTITY, v.minOrderQuantity),
      orderUnit: optionalInt(1, MAX_QUANTITY, v.orderUnit),
      deliveryDate: requiredDate,
      description: optionalText(MAX_DESCRIPTION, v.description),
      // 대표 사진(첫 장) 필수 — 등록 화면 규칙(아래 superRefine: 마스터 사진이 있으면 예외). 수정은 사진 없는 옛 매물도 열 수 있어 listingEdit 은 필수로 하지 않는다
      photos: z.array(z.string()).max(MAX_PHOTOS, v.photos),
      listingDataSheet: z.string().transform((s) => (s === "" ? undefined : s)),
    })
    // zod 4는 칸 검사가 실패해도 이 단계를 돈다 → 값이 이미 변환된 타입일 때만 비교한다
    .superRefine((d, ctx) => {
      refineUsage(d, ctx, today);
      if (Array.isArray(d.photos) && d.photos.length === 0 && d.masterPhoto === "") {
        ctx.addIssue({ code: "custom", path: ["photos"], message: v.photosRequired });
      }
      if (typeof d.minOrderQuantity === "number" && typeof d.salesQuantity === "number" && d.minOrderQuantity > d.salesQuantity) {
        ctx.addIssue({ code: "custom", path: ["minOrderQuantity"], message: v.minOrderOverSales });
      }
      // YYYY-MM-DD 문자열은 사전순 = 날짜순
      if (typeof d.deliveryDate === "string" && d.deliveryDate !== "" && d.deliveryDate < today) {
        ctx.addIssue({ code: "custom", path: ["deliveryDate"], message: v.deliveryDate });
      }
    });
}

export type ListingFormInput = z.input<ReturnType<typeof listingFormSchema>>;
export type ListingFormOutput = z.output<ReturnType<typeof listingFormSchema>>;

export const emptyListingForm: ListingFormInput = {
  prodId: "",
  manual: "",
  masterPhoto: "",
  masterDataSheet: "",
  categoryCode: "",
  prodName: "",
  prodBrand: "",
  prodNo: "",
  prodSpecInfo: "",
  prodClassNo: "",
  prodUsefulLife: "",
  warrantyMethod: "",
  replaceProd: "",
  warrantyPeriod: "",
  warrantyCoverage: "",
  testReport: "",
  certificateOfAuthen: "",
  prodState: "",
  makeDate: "",
  usePeriod: "",
  salesUnitPrice: "",
  salesQuantity: "",
  minOrderQuantity: "",
  orderUnit: "",
  deliveryDate: "",
  description: "",
  photos: [],
  listingDataSheet: "",
};
