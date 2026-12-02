// 관리자 화면 문구 (계획 2026-12-02-admin-base). 그룹·탭 이름은 lib/adminTabs.ts 의 id 로 찾는다
export const admin = {
  // 헤더 버튼 (관리자에게만 보인다)
  headerLink: "관리자",
  page: {
    title: "관리자",
    subtitle: "거래·고객·평가·데이터를 관리합니다.",
  },
  groups: {
    trade: "거래 관리",
    customer: "고객 관리",
    review: "평가 관리",
    data: "데이터",
  },
  tabs: {
    status: "거래상태",
    listings: "매물",
    inquiries: "문의",
    users: "사용자",
    review: "평가",
    data: "데이터",
  },
  backToTiles: "관리자 홈",
  preparing: "준비 중입니다.",
  checking: "확인하는 중…",
  forbidden: "관리자만 볼 수 있는 화면입니다.",
  checkFailed: "관리자 여부를 확인하지 못했습니다.",
  retry: "다시 시도",
} as const;
