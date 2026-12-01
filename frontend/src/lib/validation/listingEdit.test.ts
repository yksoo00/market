import { describe, expect, it } from "vitest";
import { listingEditSchema } from "./listingEdit";
import type { ListingEditValues } from "@/lib/listingEdit";

const today = "2026-10-02";
const base: ListingEditValues = {
  prodName: "R740",
  prodBrand: "Dell",
  prodNo: "",
  prodState: "미개봉",
  makeDate: "",
  usePeriod: "",
  salesUnitPrice: "1000",
  salesQuantity: "10",
  stockQuantity: "10",
  minOrderQuantity: "1",
  orderUnit: "1",
  deliveryDate: "2026-10-02",
  description: "",
  photos: [],
  listingDataSheet: "",
  replaceProd: "",
  warrantyPeriod: "",
  warrantyCoverage: "",
  testReport: "",
  certificateOfAuthen: "",
};

const parse = (over: Partial<ListingEditValues>, initialDelivery = "") =>
  listingEditSchema(today, initialDelivery).safeParse({ ...base, ...over });
const errorPaths = (over: Partial<ListingEditValues>, initialDelivery = "") => {
  const r = parse(over, initialDelivery);
  return r.success ? [] : [...new Set(r.error.issues.map((i) => i.path.join(".")))];
};

describe("listingEditSchema 상품 칸 (2026-11-02)", () => {
  const bad = (over: Partial<ListingEditValues>) => {
    const r = listingEditSchema(today, "", false).safeParse({ ...base, ...over });
    return r.success ? [] : [...new Set(r.error.issues.map((i) => i.path.join(".")))];
  };

  it("상품명 1~50자·제조사 1~40자 필수, 상품번호 20자까지(비워도 됨)", () => {
    expect(bad({})).toEqual([]);
    expect(bad({ prodName: "  " })).toEqual(["prodName"]);
    expect(bad({ prodName: "가".repeat(51) })).toEqual(["prodName"]);
    expect(bad({ prodBrand: "" })).toEqual(["prodBrand"]);
    expect(bad({ prodBrand: "a".repeat(41) })).toEqual(["prodBrand"]);
    expect(bad({ prodNo: "a".repeat(21) })).toEqual(["prodNo"]);
    expect(bad({ prodNo: "" })).toEqual([]);
  });

});

describe("listingEditSchema", () => {
  it("사진이 있던 매물(hadPhotos)은 사진 0장이면 photos 오류, 사진 없던 매물은 0장 통과", () => {
    const r = listingEditSchema(today, "", true).safeParse({ ...base, photos: [] });
    expect(r.success).toBe(false);
    expect(r.error?.issues.map((i) => i.path.join("."))).toEqual(["photos"]);
    expect(listingEditSchema(today, "", true).safeParse({ ...base, photos: ["k"] }).success).toBe(true);
    expect(parse({ photos: [] }).success).toBe(true);
  });

  it("정상 값은 통과하고 값은 문자열 그대로", () => {
    const r = parse({});
    expect(r.success).toBe(true);
    expect(r.data?.salesUnitPrice).toBe("1000");
  });

  it("수정에서는 재고·최소주문량·주문단위가 필수", () => {
    expect(errorPaths({ stockQuantity: "" })).toEqual(["stockQuantity"]);
    expect(errorPaths({ minOrderQuantity: "" })).toEqual(["minOrderQuantity"]);
    expect(errorPaths({ orderUnit: "" })).toEqual(["orderUnit"]);
  });

  it("숫자 칸은 숫자만(1e3·쉼표 거부), 범위를 지킨다", () => {
    expect(errorPaths({ salesUnitPrice: "1e3" })).toEqual(["salesUnitPrice"]);
    expect(errorPaths({ salesUnitPrice: "1,000" })).toEqual(["salesUnitPrice"]);
    expect(errorPaths({ salesUnitPrice: "1000000001" })).toEqual(["salesUnitPrice"]);
    expect(errorPaths({ salesQuantity: "0" })).toEqual(["salesQuantity"]);
    expect(errorPaths({ stockQuantity: "100001" })).toEqual(["stockQuantity"]);
    expect(parse({ stockQuantity: "0" }).success).toBe(true);
  });

  it("최소주문량이 판매수량보다 크면 최소주문량 칸 오류", () => {
    expect(errorPaths({ salesQuantity: "5", minOrderQuantity: "6" })).toEqual(["minOrderQuantity"]);
  });

  it("상품상태는 목록 값만 — 옛 값이 매핑되지 않아 빈 값이면 오류", () => {
    expect(errorPaths({ prodState: "" })).toEqual(["prodState"]);
    expect(errorPaths({ prodState: "양호" })).toEqual(["prodState"]);
    expect(parse({ prodState: "미개봉" }).success).toBe(true);
  });

  it("제공가능일은 필수(비우면 오류), 오늘 이후 통과, 지난 날짜는 오류", () => {
    expect(errorPaths({ deliveryDate: "" })).toEqual(["deliveryDate"]);
    expect(parse({ deliveryDate: "2026-10-02" }).success).toBe(true);
    expect(errorPaths({ deliveryDate: "2026-10-01" })).toEqual(["deliveryDate"]);
    expect(errorPaths({ deliveryDate: "2026-02-30" })).toEqual(["deliveryDate"]);
  });

  it("제공가능일이 처음 값 그대로면 지난 날짜여도 통과 (다른 칸 수정이 막히지 않게)", () => {
    expect(parse({ deliveryDate: "2020-01-01" }, "2020-01-01").success).toBe(true);
    expect(errorPaths({ deliveryDate: "2020-01-02" }, "2020-01-01")).toEqual(["deliveryDate"]);
  });

  it("설명은 200자 이하, 사진은 4장 이하", () => {
    expect(errorPaths({ description: "가".repeat(201) })).toEqual(["description"]);
    expect(parse({ description: "가".repeat(200) }).success).toBe(true);
    expect(errorPaths({ photos: ["a", "b", "c", "d", "e"] })).toEqual(["photos"]);
  });
});

describe("보증일·대체품의 옛 값", () => {
  const old = { warrantyPeriod: "7", replaceProd: "b".repeat(60) };
  const schema = listingEditSchema(today, "", false, old);

  it("저장된 값 그대로면 통과, 바꾸면 새 규칙", () => {
    expect(schema.safeParse({ ...base, ...old }).success).toBe(true);
    expect(schema.safeParse({ ...base, ...old, warrantyPeriod: "8" }).success).toBe(false);
    expect(schema.safeParse({ ...base, ...old, replaceProd: "c".repeat(41) }).success).toBe(false);
  });
});
