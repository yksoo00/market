import { describe, expect, it } from "vitest";
import { diffToUpdateRequest, editInitialValues, prodStateFromStored, type ListingEditValues } from "./listingEdit";
import type { ListingDetail } from "@/types/listing";

const detail: ListingDetail = {
  userId: "UP261008001",
  regDate: "20261001090000",
  prodId: "ELEC00010001",
  prodName: "R740",
  prodBrand: "Dell",
  prodNo: null,
  prodSpecInfo: null,
  prodClassNo: null,
  prodUsefulLife: null,
  warrantyMethod: null,
  alterProdName: null,
  tradeType: "등록",
  prodState: "중고",
  makeDate: null,
  usePeriod: null,
  salesUnitPrice: 1000,
  salesQuantity: 12,
  minOrderQuantity: 3,
  orderUnit: 3,
  deliveryDate: null,
  stockQuantity: null,
  description: null,
  listingDataSheet: "private/listings/datasheets/2026/10/a.pdf",
  photos: ["public/listings/photos/2026/10/p1.jpg", "public/listings/photos/2026/10/p2.jpg"],
  warrantyPeriod: null,
  warrantyCoverage: null,
  replaceProd: null,
  testReport: null,
  certificateOfAuthen: null,
  dtUpdate: null,
  dtExpire: null,
  category: "임시",
  categoryPath: null,
  tradeStatus: "available",
  warrantyUntil: null,
};

describe("prodStateFromStored", () => {
  it("목록 값은 그대로, 2026-11-30 이전 값은 서버 마이그레이션과 같은 규칙, 그 밖은 빈 값", () => {
    expect(prodStateFromStored("미개봉")).toBe("미개봉");
    expect(prodStateFromStored("중고")).toBe("중고");
    expect(prodStateFromStored("신품")).toBe("단순 개봉");
    expect(prodStateFromStored("신품대비 80~89%")).toBe("중고");
    expect(prodStateFromStored("양호")).toBe("");
  });
});

describe("editInitialValues", () => {
  it("숫자는 문자열로, null 은 빈 문자열로, 상태는 구간으로", () => {
    expect(editInitialValues(detail)).toEqual({
      prodName: "R740",
      prodBrand: "Dell",
      prodNo: "",
      prodState: "중고",
      makeDate: "",
      usePeriod: "",
      salesUnitPrice: "1000",
      salesQuantity: "12",
      stockQuantity: "",
      minOrderQuantity: "3",
      orderUnit: "3",
      deliveryDate: "",
      description: "",
      photos: ["public/listings/photos/2026/10/p1.jpg", "public/listings/photos/2026/10/p2.jpg"],
      listingDataSheet: "private/listings/datasheets/2026/10/a.pdf",
      replaceProd: "",
      warrantyPeriod: "",
      warrantyCoverage: "",
      testReport: "",
      certificateOfAuthen: "",
    });
  });
});

describe("diffToUpdateRequest", () => {
  const initial: ListingEditValues = editInitialValues(detail);

  it("상품 칸: 공백만 바꾼 건 안 보내고, 바뀐 건 자른 값으로, 지우면 \"\"", () => {
    expect(diffToUpdateRequest(initial, { ...initial, prodName: " R740 ", prodBrand: "Dell " })).toEqual({});
    expect(diffToUpdateRequest(initial, { ...initial, prodName: " R750 ", prodBrand: "HP" })).toEqual({ prodName: "R750", prodBrand: "HP" });
    expect(diffToUpdateRequest({ ...initial, prodNo: "A1" }, { ...initial, prodNo: "" })).toEqual({ prodNo: "" });
  });

  it("아무것도 안 바꾸면 빈 객체", () => {
    expect(diffToUpdateRequest(initial, { ...initial })).toEqual({});
  });

  it("바뀐 칸만, 숫자 칸은 숫자로", () => {
    expect(diffToUpdateRequest(initial, { ...initial, salesUnitPrice: "900", stockQuantity: "5" })).toEqual({
      salesUnitPrice: 900,
      stockQuantity: 5,
    });
  });

  it("재고를 바꾸면 수정 화면이 읽은 재고를 seenStockQuantity 로 같이 보낸다 — 안 바꾸면 보내지 않는다", () => {
    const withStock = { ...initial, stockQuantity: "10" };
    expect(diffToUpdateRequest(withStock, { ...withStock, stockQuantity: "8" })).toEqual({ stockQuantity: 8, seenStockQuantity: 10 });
    expect("seenStockQuantity" in diffToUpdateRequest(withStock, { ...withStock, salesUnitPrice: "900" })).toBe(false);
  });

  it("처음 재고가 비어 있던(옛) 매물은 본 재고를 보내지 않는다", () => {
    expect("seenStockQuantity" in diffToUpdateRequest({ ...initial, stockQuantity: "" }, { ...initial, stockQuantity: "5" })).toBe(false);
  });

  it("상태를 안 건드리면 옛 값(양호)을 서버에 다시 보내지 않는다", () => {
    expect("prodState" in diffToUpdateRequest(initial, { ...initial })).toBe(false);
    expect(diffToUpdateRequest(initial, { ...initial, prodState: "미개봉" })).toEqual({ prodState: "미개봉" });
  });

  it("제공가능일·설명을 지우면 빈 문자열(비우기)", () => {
    const withValues = { ...initial, deliveryDate: "2026-12-01", description: "설명" };
    expect(diffToUpdateRequest(withValues, { ...withValues, deliveryDate: "", description: "" })).toEqual({
      deliveryDate: "",
      description: "",
    });
  });

  it("사진은 배열이 다를 때만(전부 지우면 [])", () => {
    expect("photos" in diffToUpdateRequest(initial, { ...initial })).toBe(false);
    expect(diffToUpdateRequest(initial, { ...initial, photos: [initial.photos[1]] })).toEqual({ photos: [initial.photos[1]] });
    expect(diffToUpdateRequest(initial, { ...initial, photos: [] })).toEqual({ photos: [] });
  });

  it("사진 순서만 바뀌어도 바뀐 것(첫 장이 대표 사진)", () => {
    const [a, b] = initial.photos;
    expect(diffToUpdateRequest(initial, { ...initial, photos: [b, a] })).toEqual({ photos: [b, a] });
  });

  it("데이터시트는 지우면 \"\", 바꾸면 새 키, 그대로면 생략", () => {
    expect(diffToUpdateRequest(initial, { ...initial, listingDataSheet: "" })).toEqual({ listingDataSheet: "" });
    expect(diffToUpdateRequest(initial, { ...initial, listingDataSheet: "private/listings/datasheets/2026/10/b.pdf" })).toEqual({
      listingDataSheet: "private/listings/datasheets/2026/10/b.pdf",
    });
    expect("listingDataSheet" in diffToUpdateRequest(initial, { ...initial })).toBe(false);
  });
});

describe("diffToUpdateRequest 공백", () => {
  it("설명 앞뒤 공백만 바뀐 건 바뀐 것이 아니다 (폼은 공백을 잘라 보낸다)", () => {
    const initial = { ...editInitialValues(detail), description: "abc" };
    expect(diffToUpdateRequest(initial, { ...initial, description: "abc " })).toEqual({});
    expect(diffToUpdateRequest(initial, { ...initial, description: " abcd " })).toEqual({ description: "abcd" });
  });
});

describe("diffToUpdateRequest 보증·대체품·서류", () => {
  it("보증일을 비우면 0(없음), 대체품·서류를 지우면 빈 글자", () => {
    const initial = { ...editInitialValues(detail), warrantyPeriod: "90", replaceProd: "대체", testReport: "t.pdf" };
    expect(diffToUpdateRequest(initial, { ...initial, warrantyPeriod: "", replaceProd: "  ", testReport: "" })).toEqual({ warrantyPeriod: 0, replaceProd: "", testReport: "" });
    expect(diffToUpdateRequest(initial, { ...initial, warrantyPeriod: "120" })).toEqual({ warrantyPeriod: 120 });
  });
});

describe("제조년월일", () => {
  it("저장값 yyyyMMdd 는 YYYY-MM-DD 로 채우고, 바꾸면 yyyyMMdd 로 보낸다", () => {
    const initial = editInitialValues({ ...detail, makeDate: "20240315" });
    expect(initial.makeDate).toBe("2024-03-15");
    expect(diffToUpdateRequest(initial, { ...initial, makeDate: "2024-04-01" }).makeDate).toBe("20240401");
    expect(diffToUpdateRequest(initial, { ...initial, makeDate: "" }).makeDate).toBe("");
  });
});
