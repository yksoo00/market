export const my = {
  // 헤더 사용자 메뉴 (아이콘을 누르면 열림)
  menu: {
    label: "내 메뉴",
    myPage: "마이페이지",
    myActivity: "내 활동내역",
    myHistory: "내 거래이력",
    myProfile: "개인정보 수정",
    logout: "로그아웃",
    loggingOut: "로그아웃 중…",
    logoutFailed: "로그아웃에 실패했어요. 다시 시도해 주세요.",
    personal: "개인",
    business: "사업자",
  },
  // 신뢰 온도 (헤더 메뉴·마이페이지)
  temperature: {
    label: "신뢰 온도",
    unit: "℃",
  },
  // /my 허브
  page: {
    title: "마이페이지",
    subtitle: "내 활동내역·거래이력·개인정보로 이동해요",
  },
  hub: {
    activityDesc: "받은 요청·내 판매글·내가 보낸 견적과 구매요청",
    historyDesc: "구매가 확정된 거래 기록",
    profileDesc: "이메일·별명·주소·연락 수단 (비밀번호 확인 후)",
  },
  // /my/activity — 탭 4개 (요청·판매·구매·취소됨)
  activity: {
    title: "내 활동내역",
    tabsLabel: "활동 종류",
    tabs: { requests: "요청", sales: "판매", purchases: "구매", canceled: "취소됨" },
  },
  // /my/history — 구매확정된 거래 (trd_trade_history)
  history: {
    title: "내 거래이력",
    tabsLabel: "거래 구분",
    tabs: { all: "전체", buy: "구매", sell: "판매" },
    sides: { buy: "구매", sell: "판매" },
    columns: { date: "확정일시", side: "구분", product: "상품명", counterpart: "상대", unitPrice: "단가", quantity: "수량", amount: "금액" },
    loading: "불러오는 중…",
    loadFailed: "거래이력을 불러오지 못했어요.",
    retry: "다시 시도",
    firstPage: "1페이지로",
    emptyTitle: "아직 확정된 거래가 없어요",
    emptyDesc: "구매가 확정되면 여기에서 볼 수 있어요.",
    // 검색 + 상세 필터 (계획 2026-10-30)
    filter: {
      label: "거래이력 검색",
      // 매물 검색창과 같은 범위·문구 (2026-10-30)
      searchPlaceholder: "모델명·상품번호·제조사",
      search: "검색",
      chips: "필터",
      clear: (what: string) => `${what} 조건 지우기`,
      period: "기간 (확정일)",
      from: "시작일",
      to: "종료일",
      amount: "금액",
      minAmount: "최소 금액",
      maxAmount: "최대 금액",
      won: "원",
      sort: "정렬",
      sorts: { latest: "최신순", amountDesc: "금액높은순", amountAsc: "금액낮은순" },
      // 열 머리를 눌러 정한 정렬의 칩 글자 ("상대 ▲", 2026-11-03)
      sortColumns: { date: "확정일시", side: "구분", name: "상품명", party: "상대", unitPrice: "단가", quantity: "수량", amount: "금액" },
      apply: "적용",
      reset: "필터 초기화",
      resultCount: (n: number) => `조건에 맞는 거래 ${n.toLocaleString("ko-KR")}건`,
      emptyTitle: "조건에 맞는 거래가 없어요",
      emptyDesc: "검색어나 필터를 바꾸거나 초기화해 보세요.",
      validation: {
        q: "검색어는 100자 이하로 입력하세요.",
        date: "날짜를 yyyy-MM-dd 형식의 실제 날짜로 입력하세요.",
        dateOrder: "종료일은 시작일 이후여야 해요.",
        amount: "금액은 0원 이상 2,147,483,647원 이하의 숫자로 입력하세요.",
        amountOrder: "최대 금액은 최소 금액 이상이어야 해요.",
      },
    },
  },
  // 내 활동내역 판매 탭 — 검색 결과 화면과 같은 모양으로 내 글만
  mine: {
    title: "내 판매글",
    subtitle: "내가 등록한 판매글을 검색하고 고쳐요",
    emptyTitle: "등록한 판매글이 없어요",
    emptyAction: "판매상품 등록하기",
  },
  // 내 활동내역 구매 탭 — 내가 구매자인 진행 중 거래 (TradeList role=buyer)
  purchases: {
    emptyTitle: "아직 구매요청이 없어요",
    emptyDesc: "매물을 검색해 [구매]로 요청하면 여기에서 볼 수 있어요.",
    toSearch: "매물 검색하기",
  },
  // 내 활동내역 요청·구매 탭 검색 + 상세 필터 (계획 2026-10-30 후속). 기간·금액·정렬 문구는 history.filter 와 같다
  activityFilter: {
    // 열 머리를 눌러 정한 정렬의 칩 글자 ("상대 ▲", 2026-11-03)
    sortColumns: { name: "상품명", party: "상대", quantity: "수량", unitPrice: "단가", amount: "금액", reqDeli: "납품희망일", status: "상태" },
    label: "거래 검색",
    status: "거래상태",
    statusAll: "전체",
    period: "기간 (요청일)",
    emptyTitle: "조건에 맞는 거래가 없어요",
    emptyDesc: "검색어나 필터를 바꾸거나 초기화해 보세요.",
  },
  // 내 활동내역 요청 탭 — 내 매물에 들어온 진행 중 거래 (TradeList role=seller)
  sales: {
    emptyTitle: "받은 구매요청이 없어요",
    emptyDesc: "구매자가 내 매물에 구매요청을 보내면 여기에서 볼 수 있어요.",
    filtered: "이 매물에 들어온 요청만 보고 있어요",
    showAll: "전체 보기",
  },
  // /my/profile — 비밀번호 재확인 뒤 내 정보 수정 (설계 2026-12-04-profile-edit-design.md)
  profile: {
    title: "개인정보 수정",
    reauth: {
      desc: "개인정보를 보호하기 위해 비밀번호를 한 번 더 확인해요.",
      password: "비밀번호",
      submit: "확인",
      expired: "확인한 지 10분이 지났어요. 비밀번호를 다시 입력해 주세요.",
    },
    loading: "불러오는 중…",
    loadFailed: "내 정보를 불러오지 못했어요.",
    readonlyHint: "변경 불가",
    name: "이름",
    managerName: "담당자명",
    phone: "휴대폰",
    email: "이메일",
    nickname: "별명",
    nicknameUse: "별명 사용",
    address: "주소",
    busRegId: "사업자등록번호",
    companyType: "기업 구분",
    companyTypes: { corporate: "법인사업자", individual: "개인사업자" } as Record<string, string>,
    companyName: "기업명",
    companyOpenDate: "개업일",
    companyTel: "회사 전화",
    companyAddress: "회사 주소",
    save: "저장",
    saved: "저장했어요.",
    manager: {
      title: "담당자",
      change: "담당자 변경",
      cancel: "취소",
      desc: "새 담당자 본인인증 후 이름·휴대폰·이메일을 바꿔요.",
      verify: "새 담당자 본인인증",
      verified: "본인인증 완료",
      name: "새 담당자명",
      phone: "휴대폰 번호",
      phonePlaceholder: "숫자만 (01012345678)",
      email: "이메일",
      submit: "담당자 변경",
      done: "담당자를 바꿨어요.",
    },
    validation: {
      email: "이메일 형식으로 100자 이하로 입력하세요.",
      nickname: "별명은 2~20자로 입력하세요.",
      address: "주소는 200자 이하로 입력하세요.",
      companyAddress: "회사 주소를 200자 이하로 입력하세요.",
      companyTel: "회사 전화번호는 20자 이하로 입력하세요.",
      phone: "휴대폰 번호를 숫자 11자리(010으로 시작 등)로 입력하세요.",
    },
    errors: {
      REAUTH_LOCKED: "비밀번호 확인을 5회 이상 실패해 10분간 잠겼어요. 잠시 후 다시 시도해 주세요.",
      DUPLICATE_NICKNAME: "이미 사용 중인 별명이에요. 다른 별명을 입력하세요.",
      VERIFICATION_EXPIRED: "본인인증이 만료됐어요. 다시 인증해 주세요.",
    } as Record<string, string>,
  },
};
