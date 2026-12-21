import { describe, expect, it } from "vitest";
import type { ListingDetail } from "@/types/listing";
import {
  formatRegDate,
  infoRows,
  isAuthLost,
  isOwner,
  isValidListingPath,
  mainPhoto,
  ownerActions,
  purchaseBlockReason,
  cartBlocked,
} from "@/lib/listingDetail";

describe("ownerActions", () => {
  it("거래완료 매물은 수정·삭제 모두 숨김", () => {
    expect(ownerActions({ tradeStatus: "completed" })).toEqual({ edit: false, remove: false });
    expect(ownerActions({ tradeStatus: "available" })).toEqual({ edit: true, remove: true });
  });
});

const UUID = "UP261008001";

const base: ListingDetail = {
  userId: UUID,
  regDate: "20261001091500",
  prodId: "ELEC00010001",
  prodName: "LM324AD",
  prodBrand: "STMICROELECTRONICS",
  prodNo: "LM324AD",
  prodSpecInfo: null,
  tradeType: "등록",
  prodState: "양호",
  makeDate: null,
  usePeriod: null,
  salesUnitPrice: 320,
  salesQuantity: 1200,
  minOrderQuantity: 10,
  orderUnit: 5,
  deliveryDate: "2026-10-08",
  stockQuantity: 1200,
  description: null,
  listingDataSheet: null,
  photos: [],
  warrantyPeriod: null,
  warrantyCoverage: null,
  replaceProd: null,
  testReport: null,
  certificateOfAuthen: null,
  dtUpdate: null,
  dtExpire: null,
  category: "ELEC0001",
  categoryPath: null,
  prodClassNo: null,
  prodUsefulLife: null,
  warrantyMethod: null,
  alterProdName: null,
  tradeStatus: "available",
  warrantyUntil: null,
};

describe("isValidListingPath", () => {
  it("판매자 공개용 식별자(uid: 대문자 2자 + 숫자 9자리) + 14자리 숫자만 통과 (2026-12-02 — 로그인 아이디는 주소에 나오지 않는다)", () => {
    expect(isValidListingPath("UP261008001", "20261001091500")).toBe(true);
    expect(isValidListingPath(UUID, "20261001091500")).toBe(true);
    expect(isValidListingPath("keyuser1", "20261001091500")).toBe(false); // 로그인 아이디 모양
    expect(isValidListingPath("", "20261001091500")).toBe(false);
    expect(isValidListingPath("UP26100800", "20261001091500")).toBe(false);
    expect(isValidListingPath("UP2610080012", "20261001091500")).toBe(false);
    expect(isValidListingPath("up261008001", "20261001091500")).toBe(false);
    expect(isValidListingPath("UP/261008001", "20261001091500")).toBe(false);
    expect(isValidListingPath(UUID, "2026100109")).toBe(false);
    expect(isValidListingPath(UUID, "2026100109150a")).toBe(false);
  });
});

describe("formatRegDate", () => {
  it("yyyyMMddHHmmss → YYYY-MM-DD HH:mm", () => {
    expect(formatRegDate("20261001091500")).toBe("2026-10-01 09:15");
  });
});

describe("mainPhoto", () => {
  it("매물 사진 첫 장, 없으면 null (상품마스터 사진으로 대신하지 않음)", () => {
    expect(mainPhoto({ ...base, photos: ["a.jpg", "b.jpg"] })).toBe("a.jpg");
    expect(mainPhoto({ ...base, photos: [] })).toBeNull();
  });
});

describe("isOwner", () => {
  it("대소문자 무시 비교, meId 가 null 이면 false", () => {
    expect(isOwner(UUID.toUpperCase(), UUID)).toBe(true);
    expect(isOwner("UP261008002", UUID)).toBe(false);
    expect(isOwner(null, UUID)).toBe(false);
  });
});

describe("isAuthLost", () => {
  it("refresh 까지 실패한 401 코드만 로그인이 풀린 것, 네트워크·5xx·429 는 아님", () => {
    for (const code of ["UNAUTHENTICATED", "SESSION_EXPIRED", "UNAUTHORIZED"]) expect(isAuthLost(code)).toBe(true);
    for (const code of ["UNREACHABLE", "SERVER_ERROR", "RATE_LIMITED", "FORBIDDEN"]) expect(isAuthLost(code)).toBe(false);
  });
});


describe("purchaseBlockReason", () => {
  const OTHER = "UP261008003";
  const buyable = { ...base, stockQuantity: 10, minOrderQuantity: 2 };

  it("거래완료면 completed (로그인 여부와 관계없이)", () => {
    expect(purchaseBlockReason({ ...buyable, tradeStatus: "completed" }, null)).toBe("completed");
  });

  it("내 매물이면 own", () => {
    expect(purchaseBlockReason(buyable, UUID.toUpperCase())).toBe("own");
  });

  it("장바구니 줄이 이미 묶은 수량은 쓸 수 있는 재고에 더한다 — 재고 0 이어도 줄 수량이 최소주문량 이상이면 살 수 있다", () => {
    expect(purchaseBlockReason({ ...buyable, stockQuantity: 0, minOrderQuantity: 2 }, OTHER)).toBe("lowStock");
    expect(purchaseBlockReason({ ...buyable, stockQuantity: 0, minOrderQuantity: 2 }, OTHER, 2)).toBeNull();
  });

  it("재고가 최소주문량보다 적으면 lowStock", () => {
    expect(purchaseBlockReason({ ...buyable, stockQuantity: 1 }, OTHER)).toBe("lowStock");
    expect(purchaseBlockReason({ ...buyable, stockQuantity: null }, OTHER)).toBe("lowStock");
  });

  it("비로그인이면 login (누르면 로그인으로)", () => {
    expect(purchaseBlockReason(buyable, null)).toBe("login");
  });

  it("살 수 있으면 null", () => {
    expect(purchaseBlockReason(buyable, OTHER)).toBeNull();
  });
});

describe("purchaseBlockReason — 수락된 견적에서 연 구매 창", () => {
  const OTHER = "UP261008003";

  it("재고 1을 전부 수락해 남은 재고가 0 이어도 막지 않는다 (2026-12-04 문의)", () => {
    expect(purchaseBlockReason({ ...base, stockQuantity: 0, minOrderQuantity: 1 }, OTHER, 0, true)).toBeNull();
  });

  it("수락 뒤 판매자가 최소주문량을 올렸거나 재고가 비어 있어도 막지 않는다 — 서버도 다시 보지 않는다", () => {
    expect(purchaseBlockReason({ ...base, stockQuantity: 0, minOrderQuantity: 3 }, OTHER, 0, true)).toBeNull();
    expect(purchaseBlockReason({ ...base, stockQuantity: null, minOrderQuantity: 1 }, OTHER, 0, true)).toBeNull();
  });

  it("거래완료·내 매물·비로그인은 그대로 막는다", () => {
    expect(purchaseBlockReason({ ...base, stockQuantity: 0, tradeStatus: "completed" }, OTHER, 0, true)).toBe("completed");
    expect(purchaseBlockReason({ ...base, stockQuantity: 0 }, UUID, 0, true)).toBe("own");
    expect(purchaseBlockReason({ ...base, stockQuantity: 0 }, null, 0, true)).toBe("login");
  });
});

describe("infoRows", () => {
  it("이미지에 있던 행 먼저, 나머지 컬럼 뒤 — 순서·라벨 고정", () => {
    expect(infoRows(base).map((r) => r.label)).toEqual([
      "제조사",
      "상품코드",
      "제공가능일",
      "상태",
      "제조년월일",
      "사용기간",
      "단가",
      "수량",
      "카테고리",
      "거래종류",
      "물품분류번호",
      "보증년수",
      "정품보증방법",
      "대체상품명",
      "최소주문수량",
      "주문단위",
      "등록수량",
      "보증기한",
      "불량지원",
      "등록일",
    ]);
  });

  it("단가는 천 단위 + 원, 수량은 천 단위", () => {
    const value = (d: ListingDetail, label: string) => infoRows(d).find((r) => r.label === label)?.value;
    expect(value(base, "단가")).toBe("320원");
    expect(value({ ...base, salesUnitPrice: 3_500_000 }, "단가")).toBe("3,500,000원");
    expect(value(base, "수량")).toBe("1,200");
    expect(value(base, "등록일")).toBe("2026-10-01 09:15");
  });

  it("상품 새 칸: 보증년수는 N개월, 없으면 –", () => {
    const value = (d: ListingDetail, label: string) => infoRows(d).find((r) => r.label === label)?.value;
    const full = { ...base, prodClassNo: "43211503", prodUsefulLife: 24, warrantyMethod: "제조사 보증", alterProdName: "LM324B" };
    expect(value(full, "물품분류번호")).toBe("43211503");
    expect(value(full, "보증년수")).toBe("24개월");
    expect(value(full, "정품보증방법")).toBe("제조사 보증");
    expect(value(full, "대체상품명")).toBe("LM324B");
    expect(value(base, "보증년수")).toBe("–");
    expect(value(base, "물품분류번호")).toBe("–");
  });

  it("빈 값은 – 로, 상품코드는 mono", () => {
    const rows = infoRows({ ...base, deliveryDate: null, stockQuantity: null });
    expect(rows.find((r) => r.label === "제공가능일")?.value).toBe("–");
    expect(rows.find((r) => r.label === "수량")?.value).toBe("–");
    expect(rows.find((r) => r.label === "상품코드")?.mono).toBe(true);
  });
});

describe("infoRows 카테고리", () => {
  const categoryValue = (d: ListingDetail) => infoRows(d).find((r) => r.label === "카테고리")?.value;

  it("경로가 있으면 대 > 중 > 소, 목록에 없는 옛 코드면 코드 그대로", () => {
    expect(categoryValue({ ...base, category: "U01-V02-W004", categoryPath: "가전 > 가전 기타 > 가전 기타" })).toBe(
      "가전 > 가전 기타 > 가전 기타",
    );
    expect(categoryValue({ ...base, categoryPath: null })).toBe("ELEC0001");
  });
});

describe("cartBlocked", () => {
  const OTHER = "UP261008003";
  const buyable = { ...base, stockQuantity: 10, minOrderQuantity: 2 };

  // 서버 CartService 와 같은 규칙: 거래완료·내 매물만 막는다. 재고 부족은 나중에 살 수 있어 담을 수 있다
  it("거래완료·내 매물이면 막고, 재고 부족·비로그인은 막지 않는다", () => {
    expect(cartBlocked({ ...buyable, tradeStatus: "completed" }, OTHER)).toBe(true);
    expect(cartBlocked(buyable, UUID.toUpperCase())).toBe(true);
    expect(cartBlocked({ ...buyable, stockQuantity: 0 }, OTHER)).toBe(false);
    expect(cartBlocked(buyable, null)).toBe(false);
  });
});

describe("infoRows 제조년월일", () => {
  it("yyyyMMdd 를 YYYY-MM-DD 로 보인다", () => {
    expect(infoRows({ ...base, makeDate: "20240315" }).find((r) => r.key === "makeDate")?.value).toBe("2024-03-15");
  });
});
