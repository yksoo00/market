export type TradeStatus = "available" | "completed";

/** POST /api/v1/listings 요청. 백엔드 ListingCreateRequest 와 1:1 (선택 필드는 보내지 않으면 서버 기본값) */
export interface ListingCreateRequest {
  /** 상품마스터에서 고른 상품. 있으면 서버가 마스터 값을 쓰고 아래 상품 칸은 무시한다 (보내지도 않는다) */
  prodId?: string;
  // 상품 칸 — 마스터를 안 고른(직접 입력) 등록에서 categoryCode·prodName·prodBrand 필수
  categoryCode?: string;
  prodName?: string;
  prodNo?: string;
  prodBrand?: string;
  prodSpecInfo?: string;
  prodClassNo?: string;
  /** 보증년수 — 개월 수 (USEFUL_LIFE_MONTHS) */
  prodUsefulLife?: number;
  warrantyMethod?: string;
  alterProdName?: string;
  productDataSheet?: string;
  tradeType: string;
  /** 드롭다운 값 (lib/validation/listing PROD_STATES) */
  prodState: string;
  /** yyyyMMdd */
  makeDate?: string;
  /** 사용기간(개월). 중고만 */
  usePeriod?: number;
  salesUnitPrice: number;
  salesQuantity: number;
  minOrderQuantity?: number;
  orderUnit?: number;
  /** YYYY-MM-DD */
  deliveryDate?: string;
  description?: string;
  /** 업로드 키 (POST /api/v1/uploads 응답) */
  listingDataSheet?: string;
  photos?: string[];
}

/** 등록 응답(ListingResponse) 중 상세 화면으로 이동하는 데 쓰는 키만. 전체 응답 타입은 상세 화면 작업이 정의한다 */
export interface ListingCreated {
  userId: string;
  regDate: string;
}

/** POST /api/v1/uploads 의 kind 중 매물 등록 폼이 쓰는 것 */
export type ListingUploadKind =
  | "listing-photo"
  | "listing-datasheet"
  | "listing-test-report"
  | "listing-certificate";

/** 검색 결과 행. 백엔드 검색 API를 만들 때 DTO를 이와 1:1로 맞춘다 */
export interface ListingSearchItem {
  userId: string;
  /** yyyyMMddHHmmss. userId와 함께 매물 식별자 */
  regDate: string;
  /** 상품번호(제조사 번호) */
  prodNo: string | null;
  prodName: string;
  prodBrand: string;
  category: string;
  /** 상품설명 (listings.prod_description) */
  prodDescription: string | null;
  hasDataSheet: boolean;
  hasPhoto: boolean;
  /** 대표 사진 저장소 키(첫 번째로 있는 사진). 없으면 null. 장바구니 카드가 `fileUrl()` 로 보인다 (2026-11-03) */
  mainPhoto: string | null;
  // 아래 5개는 등록 후 추가등록(PATCH)으로만 채워져 비어 있는 경우가 흔하다 (PR #17)
  /** 보증기한 YYYY-MM-DD. DB는 일수(warranty_period)라 백엔드가 등록일 + 일수로 계산해 내려준다 */
  warrantyUntil: string | null;
  /** 불량지원방법 (warranty_coverage: 대체/환불) */
  warrantyCoverage: string | null;
  hasReplaceProd: boolean;
  hasTestReport: boolean;
  hasCertificate: boolean;
  /** 상품상태. 옛 매물은 목록 밖 글일 수 있다 */
  prodState: string;
  usePeriod: number | null;
  stockQuantity: number | null;
  salesUnitPrice: number;
  /** YYYY-MM-DD */
  deliveryDate: string | null;
  /** 백엔드는 dt_expire가 비면 available, 있으면 completed (decisions.md 2026-10-01) */
  tradeStatus: TradeStatus;
  minOrderQuantity: number | null;
  orderUnit: number | null;
  /** "대 > 중 > 소" 이름. 카테고리 목록에 없는 옛 코드면 null (그땐 category 코드를 보여 준다) */
  categoryPath: string | null;
}

/** 검색 API 한 페이지. total 은 같은 조건의 전체 개수(커서와 무관) */
export interface ListingSearchPage {
  items: ListingSearchItem[];
  total: number;
  /** 페이지 번호 방식 응답 (요청에 page 를 항상 보낸다, 설계 2026-10-27 PR 5) */
  page: number;
  totalPages: number;
}

/** 매물 상세. 백엔드 ListingResponse 와 1:1 */
export interface ListingDetail {
  userId: string;
  /** yyyyMMddHHmmss */
  regDate: string;
  prodId: string;
  prodName: string;
  prodBrand: string;
  prodNo: string | null;
  prodSpecInfo: string | null;
  prodClassNo: string | null;
  /** 보증년수 — 개월 수 */
  prodUsefulLife: number | null;
  warrantyMethod: string | null;
  alterProdName: string | null;
  tradeType: string;
  prodState: string;
  /** yyyyMMdd */
  makeDate: string | null;
  usePeriod: number | null;
  salesUnitPrice: number;
  salesQuantity: number;
  minOrderQuantity: number;
  orderUnit: number;
  /** YYYY-MM-DD */
  deliveryDate: string | null;
  stockQuantity: number | null;
  description: string | null;
  /** 저장소 키 */
  listingDataSheet: string | null;
  /** 저장소 키 0~4개 */
  photos: string[];
  warrantyPeriod: number | null;
  warrantyCoverage: string | null;
  replaceProd: string | null;
  testReport: string | null;
  certificateOfAuthen: string | null;
  dtUpdate: string | null;
  dtExpire: string | null;
  category: string;
  /** "대 > 중 > 소" 이름. 카테고리 목록에 없는 옛 코드면 null (그땐 category 코드를 보여 준다) */
  categoryPath: string | null;
  tradeStatus: TradeStatus;
  /** 등록일 + 보증 일수, YYYY-MM-DD */
  warrantyUntil: string | null;
}

/** PATCH /api/v1/listings/{userId}/{regDate} 요청. 백엔드 ListingUpdateRequest 와 1:1 — 생략 = 안 바꿈, 파일·납기일·설명 칸의 "" = 비우기 */
export interface ListingUpdateRequest {
  prodState?: string;
  /** yyyyMMdd, "" = 비우기 */
  makeDate?: string;
  usePeriod?: number;
  salesUnitPrice?: number;
  salesQuantity?: number;
  minOrderQuantity?: number;
  orderUnit?: number;
  deliveryDate?: string;
  stockQuantity?: number;
  description?: string;
  listingDataSheet?: string;
  photos?: string[];
  /** 일수. 화면은 개월 드롭다운(개월 × 30) */
  warrantyPeriod?: number;
  /** 대체 / 환불. "" = 비우기 */
  warrantyCoverage?: string;
  replaceProd?: string;
  testReport?: string;
  certificateOfAuthen?: string;
  // 상품 칸 (2026-11-02 행 안 수정 폐지로 지금 화면에서 보내는 곳 없음). 이름·제조사가 바뀌면 이 매물만 다른 상품으로, 나머지는 단독 사용일 때만 (서버 422 PRODUCT_SHARED).
  // 번호·사양은 "" = 비우기
  categoryCode?: string;
  prodName?: string;
  prodBrand?: string;
  prodNo?: string;
  prodSpecInfo?: string;
}

/** GET /api/v1/listings/mine 의 한 줄. 백엔드 ListingMineItemResponse 와 1:1 */
export interface ListingMineItem {
  userId: string;
  /** yyyyMMddHHmmss */
  regDate: string;
  prodNo: string | null;
  prodName: string;
  prodBrand: string;
  /** 보증기간·불량지원·대체품·테스트리포트·인증서 중 채운 개수 (0~5) */
  extraFilled: number;
}

export interface ListingMinePage {
  items: ListingMineItem[];
  nextCursor: string | null;
}

/** GET /api/v1/products?q= 의 한 줄. 백엔드 ProductSearchItemResponse 와 1:1. 파일 칸은 업로드 키(없으면 null) */
export interface ProductSearchItem {
  prodId: string;
  categoryCode: string;
  categoryName: string | null;
  prodName: string;
  prodNo: string | null;
  prodBrand: string;
  prodSpecInfo: string | null;
  prodClassNo: string | null;
  /** 보증년수 — 개월 수 */
  prodUsefulLife: number | null;
  warrantyMethod: string | null;
  alterProdName: string | null;
  prodDataSheet: string | null;
  prodPhoto1: string | null;
}

/** GET /api/v1/products/page 의 한 줄 — 위 칸 + 판매 가능한 매물 수(재고가 있고 거래완료가 아닌 것). 백엔드 ProductPageItemResponse 와 1:1 */
export interface ProductPageItem extends ProductSearchItem {
  listingCount: number;
}

/** GET /api/v1/products/page 의 한 페이지 (큰 검색 모달). 백엔드 ProductSearchPageResponse 와 1:1 */
export interface ProductSearchPage {
  items: ProductPageItem[];
  page: number;
  totalPages: number;
  total: number;
}

/** GET /api/v1/categories 의 한 줄. 백엔드 CategoryResponse 와 1:1. parentCode 는 조각(`Q01`) */
export interface CategoryItem {
  categoryCode: string;
  categoryName: string;
  categoryDepth: string;
  /** 대·중·소 */
  categoryClass: string;
  parentCode: string | null;
}
