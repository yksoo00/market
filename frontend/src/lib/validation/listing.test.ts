import { describe, expect, it } from "vitest";
import { listing } from "@/messages/listing";
import { emptyListingForm, listingFormSchema, PROD_STATES, type ListingFormInput } from "./listing";

const schema = listingFormSchema("2026-10-02");
const valid: ListingFormInput = {
  ...emptyListingForm,
  categoryCode: "ELEC0001",
  prodName: "PowerEdge R740",
  prodBrand: "Dell",
  prodState: "미개봉",
  makeDate: "",
  usePeriod: "",
  salesUnitPrice: "1000",
  salesQuantity: "1",
  deliveryDate: "2026-10-02",
  photos: ["public/listings/photos/2026/10/a.jpg"],
};
const parse = (over: Partial<ListingFormInput>) => schema.safeParse({ ...valid, ...over });

/** 오류가 난 경로 목록 */
const errorPaths = (over: Partial<ListingFormInput>) => {
  const r = parse(over);
  return r.success ? [] : [...new Set(r.error.issues.map((i) => i.path.join(".")))];
};

describe("listingFormSchema", () => {
  it("필수 칸만 채우면 성공", () => {
    expect(parse({}).success).toBe(true);
  });

  it("필수 칸이 비면 그 칸에 오류", () => {
    for (const name of ["categoryCode", "prodName", "prodBrand", "salesUnitPrice", "salesQuantity"] as const) {
      expect(errorPaths({ [name]: "" })).toEqual([name]);
    }
  });

  it("문자열은 앞뒤 공백을 지우고 길이를 센다", () => {
    expect(parse({ prodName: "  a  " }).data?.prodName).toBe("a");
    expect(errorPaths({ prodName: "   " })).toEqual(["prodName"]);
    expect(errorPaths({ prodName: "가".repeat(51) })).toEqual(["prodName"]);
    expect(errorPaths({ categoryCode: "A".repeat(13) })).toEqual(["categoryCode"]);
    expect(parse({ categoryCode: "P01-Q01-R001" }).success).toBe(true);
    expect(errorPaths({ prodNo: "A".repeat(21) })).toEqual(["prodNo"]);
    expect(errorPaths({ prodSpecInfo: "A".repeat(101) })).toEqual(["prodSpecInfo"]);
    expect(errorPaths({ description: "A".repeat(201) })).toEqual(["description"]);
    expect(parse({ prodName: "가".repeat(50), description: "A".repeat(200) }).success).toBe(true);
  });

  it("상품 새 칸: 제조사 40자, 물품분류번호 20, 정품보증방법 20, 대체품 40 (정의서, 2026-10-27 설계 PR 2)", () => {
    expect(errorPaths({ prodBrand: "가".repeat(41) })).toEqual(["prodBrand"]);
    expect(parse({ prodBrand: "가".repeat(40) }).success).toBe(true);
    expect(errorPaths({ prodClassNo: "A".repeat(21) })).toEqual(["prodClassNo"]);
    expect(errorPaths({ warrantyMethod: "A".repeat(21) })).toEqual(["warrantyMethod"]);
    expect(errorPaths({ replaceProd: "가".repeat(41) })).toEqual(["replaceProd"]);
    for (const bad of ["13", "1081", "0"]) expect(errorPaths({ warrantyPeriod: bad })).toEqual(["warrantyPeriod"]);
    for (const ok of ["", "14", "1080"]) expect(parse({ warrantyPeriod: ok }).success).toBe(true);
    expect(parse({ prodClassNo: " ", warrantyMethod: "", replaceProd: "" }).data?.prodClassNo).toBeUndefined();
  });

  it("보증년수는 개월 목록(3·6·…·60)에서 — 목록 밖은 오류, 안 고르면 없음 (사용자 결정 2026-10-28)", () => {
    for (const bad of ["4", "0", "63", "1.5", "-3"]) {
      expect(errorPaths({ prodUsefulLife: bad })).toEqual(["prodUsefulLife"]);
    }
    expect(parse({ prodUsefulLife: "" }).data?.prodUsefulLife).toBeUndefined();
    expect(parse({ prodUsefulLife: "3" }).data?.prodUsefulLife).toBe(3);
    expect(parse({ prodUsefulLife: "60" }).data?.prodUsefulLife).toBe(60);
  });

  it("단가 0~10억, 수량 1~100,000 정수", () => {
    expect(parse({ salesUnitPrice: "0" }).data?.salesUnitPrice).toBe(0);
    expect(parse({ salesUnitPrice: "1000000000" }).data?.salesUnitPrice).toBe(1_000_000_000);
    for (const bad of ["1000000001", "1,000", "-1", "1.5", "1e3", " 5"]) {
      expect(errorPaths({ salesUnitPrice: bad })).toEqual(["salesUnitPrice"]);
    }
    expect(parse({ salesQuantity: "100000" }).data?.salesQuantity).toBe(100_000);
    for (const bad of ["0", "100001"]) {
      expect(errorPaths({ salesQuantity: bad })).toEqual(["salesQuantity"]);
    }
  });

  it("최소주문량·주문단위는 비우면 undefined, 범위 밖이면 오류", () => {
    const d = parse({}).data;
    expect([d?.minOrderQuantity, d?.orderUnit]).toEqual([undefined, undefined]);
    // 등록엔 재고 칸이 없다 — 서버가 재고 = 판매수량으로 저장 (재고는 수정 화면에서)
    expect(d).not.toHaveProperty("stockQuantity");
    expect(errorPaths({ minOrderQuantity: "0" })).toEqual(["minOrderQuantity"]);
    expect(errorPaths({ orderUnit: "100001" })).toEqual(["orderUnit"]);
  });

  it("최소주문량이 판매수량보다 크면 최소주문량 칸에 오류", () => {
    expect(errorPaths({ salesQuantity: "5", minOrderQuantity: "6" })).toEqual(["minOrderQuantity"]);
    expect(parse({ salesQuantity: "5", minOrderQuantity: "5" }).success).toBe(true);
  });

  it("사용기간은 중고만 필수(0~600), 다른 상태에 남은 값은 검사하지 않는다", () => {
    expect(errorPaths({ prodState: "중고", usePeriod: "" })).toEqual(["usePeriod"]);
    for (const bad of ["601", "-1", "1.5"]) expect(errorPaths({ prodState: "중고", usePeriod: bad })).toEqual(["usePeriod"]);
    for (const ok of ["0", "600"]) expect(parse({ prodState: "중고", usePeriod: ok }).success).toBe(true);
    expect(parse({ prodState: "미개봉", usePeriod: "999" }).success).toBe(true);
  });

  it("제조년월일은 선택, 1980-01-01 ~ 오늘의 실제 날짜", () => {
    for (const ok of ["", "1980-01-01", "2024-02-29", "2026-10-02"]) expect(parse({ makeDate: ok }).success).toBe(true);
    for (const bad of ["1979-12-31", "2999-01-01", "2023-02-29", "2024-03", "20240315"]) expect(errorPaths({ makeDate: bad })).toEqual(["makeDate"]);
  });

  it("날짜 칸을 덜 채우면(브라우저가 값을 빈 글자로 준다) 선택 칸이어도 오류", () => {
    expect(errorPaths({ makeDate: "", makeDateIncomplete: true })).toEqual(["makeDate"]);
    expect(parse({ makeDate: "2024-03-15", makeDateIncomplete: false }).success).toBe(true);
  });

  it("상품상태는 드롭다운 값만, 안 고르면 필수 오류", () => {
    for (const ok of PROD_STATES) expect(parse({ prodState: ok, usePeriod: ok === "중고" ? "3" : "" }).success).toBe(true);
    expect(errorPaths({ prodState: "" })).toEqual(["prodState"]);
    expect(errorPaths({ prodState: "양호" })).toEqual(["prodState"]);
  });

  it("제공가능일은 오늘부터, 없는 날짜 거부", () => {
    expect(parse({ deliveryDate: "2026-10-02" }).success).toBe(true);
    expect(errorPaths({ deliveryDate: "2026-10-01" })).toEqual(["deliveryDate"]);
    expect(errorPaths({ deliveryDate: "2027-02-30" })).toEqual(["deliveryDate"]);
  });

  it("제공가능일이 비면 필수 오류 — 정의서 NOT NULL (2026-10-27)", () => {
    expect(errorPaths({ deliveryDate: "" })).toEqual(["deliveryDate"]);
    expect(parse({ deliveryDate: "" }).error?.issues[0]?.message).toBe(listing.validation.required);
  });

  it("대표 사진(첫 장)이 없으면 오류", () => {
    expect(errorPaths({ photos: [] })).toEqual(["photos"]);
    expect(parse({ photos: [] }).error?.issues[0]?.message).toBe(listing.validation.photosRequired);
  });

  it("고른 상품마스터에 사진이 있으면 올린 사진이 없어도 통과, 마스터에도 없으면 오류", () => {
    expect(parse({ photos: [], prodId: "KP-2026-000001", masterPhoto: "public/listings/photos/2026/10/m.jpg" }).success).toBe(true);
    expect(errorPaths({ photos: [], prodId: "KP-2026-000001", masterPhoto: "" })).toEqual(["photos"]);
  });

  it("사진은 4장까지", () => {
    expect(parse({ photos: ["a", "b", "c", "d"] }).success).toBe(true);
    expect(errorPaths({ photos: ["a", "b", "c", "d", "e"] })).toEqual(["photos"]);
  });
});
