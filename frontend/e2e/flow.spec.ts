import { expect, test, type Page } from "@playwright/test";
import { auth } from "@/messages/auth";
import { common } from "@/messages/common";
import { home } from "@/messages/home";
import { listing } from "@/messages/listing";
import { my } from "@/messages/my";
import { search } from "@/messages/search";
import { signup } from "@/messages/signup";

// 칸 옆 [중복확인] — 순서(first/nth)가 아니라 그 칸이 든 줄에서 찾는다 (칸 순서·별명 사용 여부가 바뀌어도 맞는 버튼)
const checkButton = (page: Page, name: string) =>
  page.locator(`input[name="${name}"]`).locator("xpath=ancestor::div[.//button][1]").getByRole("button", { name: signup.form.check });

// 가입 → 로그인 → 매물 등록 → 상세 → 마이페이지 → 내 판매글(행 안 수정). 실행마다 새 계정이라 로컬 DB 에 사용자·매물이 하나씩 남는다 (서로 안 겹침)
// 방금 등록한 글의 표 행 (다른 글이 함께 보여도 이 행만 본다)
const rowOf = (page: Page, name: string) => page.getByRole("table").getByRole("row").filter({ hasText: name });

test("가입 → 로그인 → 매물 등록 → 상세 → 마이페이지 → 내 판매글 → 상세에서 수정", async ({ page }) => {
  // 아이디(영문 소문자·숫자 5~20)·닉네임(2~20)·휴대폰 뒤 8자리를 실행마다 다르게
  const stamp = Date.now().toString().slice(-8);
  const loginId = `e2e${stamp}`;
  const nickname = `테스트${stamp.slice(-6)}`;
  const password = "Test1234!@";
  const prodName = `E2E 서버 ${stamp}`;

  await test.step("개인 가입 — 본인인증 → 정보 → 별명 → 약관 → 완료 팝업 → 로그인 화면", async () => {
    await page.goto("/signup/personal/form");
    // 본인인증 전에는 입력이 막혀 있다 (임시 인증: 누르면 바로 성공)
    await expect(page.locator('input[name="name"]')).toBeDisabled();
    await page.getByRole("button", { name: auth.verify.button }).click();
    await expect(page.getByText(signup.verify.done)).toBeVisible();
    await page.locator('input[name="name"]').fill("홍길동");
    await page.locator("#nicknameUsage").click();
    await page.locator('input[name="nickname"]').fill(nickname);
    await checkButton(page, "nickname").click();
    await expect(page.getByText(signup.form.available.nickname)).toBeVisible();
    await page.locator('input[name="loginId"]').fill(loginId);
    await checkButton(page, "loginId").click();
    await expect(page.getByText(signup.form.available.loginId)).toBeVisible();
    await page.locator('input[name="emailLocal"]').fill(loginId);
    await page.locator('input[name="password"]').fill(password);
    await page.locator('input[name="passwordConfirm"]').fill(password);
    await page.locator('input[name="phoneMid"]').fill(stamp.slice(0, 4));
    await page.locator('input[name="phoneLast"]').fill(stamp.slice(4, 8));
    const submit = page.getByRole("button", { name: signup.form.submit });
    // 약관 동의 전에는 가입 버튼이 꺼져 있다
    await expect(submit).toBeDisabled();
    await page.getByRole("checkbox", { name: signup.terms.all }).click();
    await expect(submit).toBeEnabled();
    await submit.click();
    const done = page.getByRole("dialog", { name: signup.result.title });
    await expect(done).toBeVisible();
    await done.getByRole("button", { name: signup.result.toLogin }).click();
    await expect(page).toHaveURL(/\/login$/);
  });

  await test.step("로그인 — 헤더 [로그인]은 홈 | 로그인, 로그인하면 홈 전체 화면", async () => {
    await page.goto("/");
    await page.getByRole("banner").getByRole("link", { name: home.login, exact: true }).click();
    // 로그인은 주기능 칸(주소창), 왼쪽에 홈 칸
    await expect(page).toHaveURL(/\/login$/);
    await expect(page.locator('iframe[src="/"]')).toBeVisible();
    const loginPane = page;
    // 가입 유형 선택 화면 없이 탭마다 바로 그 유형의 가입으로 간다
    await expect(loginPane.getByRole("link", { name: auth.login.signup })).toHaveAttribute("href", "/signup/personal/form");
    await loginPane.getByRole("tab", { name: auth.tabs.business }).click();
    await expect(loginPane.getByRole("link", { name: auth.login.signup })).toHaveAttribute("href", "/signup/business/form");
    await loginPane.getByRole("tab", { name: auth.tabs.personal }).click();

    await loginPane.locator('input[name="loginId"]').fill(loginId);
    await loginPane.locator('input[name="password"]').fill(password);
    await loginPane.getByRole("button", { name: auth.login.submit, exact: true }).click();
    await expect(page.getByRole("button", { name: my.menu.label })).toBeVisible();
    await expect(page.locator("iframe")).toHaveCount(0);
    await expect(page).toHaveURL(/\/$/);
  });

  await test.step("헤더 앱 메뉴(∷) — 아이콘을 고르면 메뉴가 닫히고 홈 | 그 기능", async () => {
    await page.getByRole("banner").getByRole("button", { name: home.quick.apps, exact: true }).click();
    await page.getByRole("menuitem", { name: home.quick.sellBulk }).click();
    await expect(page.getByRole("menu")).toBeHidden();
    await expect(page).toHaveURL(/\/listings\/bulk$/);
    await expect(page.locator('iframe[src="/"]')).toBeVisible();
  });

  await test.step("매물 등록 — 마지막 칸 입력 직후 [등록]이 켜진다", async () => {
    await page.goto("/listings/new");
    await page.locator("#makeDate").focus();
    await page.keyboard.type("2024");
    for (let i = 0; i < 4; i++) await page.keyboard.press("Tab");
    await expect(page.locator("#makeDate-error")).toHaveText(listing.validation.makeDate);
    await page.locator("#makeDate").fill("2024-03-15");
    await page.locator("#makeDate").press("Tab");
    await expect(page.locator("#makeDate-error")).toHaveCount(0);
    await page.reload();
    // 처음엔 상품 칸이 잠겨 있다 — 상품 찾기에서 "직접 입력"을 골라야 열린다
    await expect(page.locator('input[name="prodName"]')).toHaveAttribute("readonly", "");
    await page.locator("#productPicker").click();
    await page.getByRole("option", { name: listing.form.master.manualOption }).click();
    await expect(page.locator('input[name="prodName"]')).not.toHaveAttribute("readonly", "");
    // 직접 입력은 칸에 글자로 남지 않고, 고르자마자 빨간 오류가 뜨지 않는다 (검증은 칸을 건드린 뒤)
    await expect(page.locator("#productPicker")).toHaveValue("");
    await expect(page.locator("form").getByRole("alert")).toHaveCount(0);
    // 카테고리는 패널에서 대 → 중 → 소 순서로 누른다 (P01-Q01-R001 = 인텔 CPU)
    await page.locator("#categoryPicker").click();
    await page.getByRole("button", { name: "PC주요부품" }).click();
    await page.getByRole("button", { name: "CPU/프로세서" }).click();
    await page.getByRole("button", { name: "인텔 CPU" }).click();
    await page.locator('input[name="prodBrand"]').fill("Dell");
    await page.locator('input[name="prodName"]').fill(prodName);
    await page.locator("#prodState").selectOption("미개봉");
    await page.locator('input[name="salesUnitPrice"]').fill("1500000");
    // 대표 사진은 필수. 서버는 확장자와 매직 바이트(JPEG 머리)만 본다
    await page.locator('input[type="file"][accept*=".jpg"]').setInputFiles({
      name: "main.jpg",
      mimeType: "image/jpeg",
      buffer: Buffer.from([0xff, 0xd8, 0xff, 0xe0, 0, 0x10, 0x4a, 0x46, 0x49, 0x46, 0, 1]),
    });
    await expect(page.getByRole("status", { name: listing.form.uploading })).toBeHidden();
    const submit = page.getByRole("button", { name: listing.form.submit, exact: true });
    await expect(submit).toBeDisabled();
    // 마지막 필수 칸: blur 없이 입력만 한 상태에서 버튼이 켜져야 한다 (onBlur 모드 때 첫 클릭이 꺼진 버튼에 먹히던 문제)
    await page.locator('input[name="salesQuantity"]').fill("3");
    // 제공가능일 필수 (2026-10-27)
    await page.locator('input[name="deliveryDate"]').fill(new Date(Date.now() + 7 * 86_400_000).toISOString().slice(0, 10));
    await expect(submit).toBeEnabled();
    await submit.click();
    await expect(page).toHaveURL(/\/listings\/[A-Za-z0-9]{1,20}\/\d{14}$/);
    await expect(page.getByText(prodName).first()).toBeVisible();
  });

  await test.step("마이페이지 허브 — 헤더 메뉴에서 열면 홈 | 마이페이지 (보던 상세는 닫힌다)", async () => {
    await page.getByRole("button", { name: my.menu.label }).click();
    await page.getByRole("menuitem", { name: my.menu.myPage }).click();
    // 메뉴는 이동 뒤 닫혀야 한다 (타일 엔진의 링크 가로채기와 Radix 닫기가 부딪히던 문제)
    await expect(page.getByRole("menu")).toBeHidden();
    await expect(page).toHaveURL(/\/my$/);
    await expect(page.getByText(nickname).first()).toBeVisible();
    await expect(page.locator("iframe")).toHaveCount(1);
  });

  await test.step("마이페이지 바로가기 — 마이페이지 칸이 그 화면으로 바뀐다 (홈 | 내 활동내역, 3분할 아님) — 판매 탭은 같은 칸에서 바뀐다", async () => {
    await page.getByRole("main").getByRole("link", { name: my.menu.myActivity }).click();
    await expect(page).toHaveURL(/\/my\/activity$/);
    await page.getByRole("link", { name: my.activity.tabs.sales, exact: true }).click();
    await expect(page).toHaveURL(/\/my\/activity\?tab=sales$/);
    await expect(rowOf(page, prodName)).toBeVisible();
    await expect(page.locator("iframe")).toHaveCount(1);
  });

  await test.step("내 활동내역 판매 탭 — 검색 화면 모양으로 방금 글이 보이고, 수정은 상세의 [수정]에서만 한다", async () => {
    await page.getByRole("button", { name: my.menu.label }).click();
    await page.getByRole("menuitem", { name: my.menu.myActivity }).click();
    await expect(page.getByRole("menu")).toBeHidden();
    await expect(page).toHaveURL(/\/my\/activity/);
    await page.goto("/my/activity?tab=sales");
    // 표와 모바일 카드가 둘 다 그려지므로(하나는 CSS 로 숨김) 표 안에서 찾는다
    await expect(rowOf(page, prodName)).toBeVisible();
    // 표에는 [수정]이 없다 (사용자 지시 2026-11-02 — 행 안 수정 폐지)
    await expect(page.getByRole("table").getByRole("button", { name: /수정$/ })).toHaveCount(0);
    await expect(page.getByRole("table").getByRole("link", { name: /수정$/ })).toHaveCount(0);

    // 상세 → [수정] → 수정 화면에서 상품상태·설명을 고친다
    const detailHref = await rowOf(page, prodName).getByRole("link", { name: prodName }).getAttribute("href");
    await page.goto(detailHref!);
    // 상세(주기능 칸)의 [수정]이 수정 화면을 연다 — 이제 유일한 수정 길. 수정 화면은 칸 규칙대로 보조 칸(iframe)에 뜬다
    await page.getByRole("link", { name: listing.detail.edit, exact: true }).click();
    await expect(page.locator(`iframe[src="${detailHref}/edit"]`)).toBeVisible();
    // 입력은 넓은 전체 화면에서
    await page.goto(`${detailHref}/edit`);
    const save = page.getByRole("button", { name: listing.edit.save, exact: true });
    await expect(save).toBeDisabled();
    await page.locator("#prodState").selectOption("단순 개봉");
    await page.getByLabel(listing.form.description, { exact: false }).fill("E2E 설명");
    await expect(save).toBeEnabled();
    await save.click();
    await expect.poll(() => new URL(page.url()).pathname).toBe(detailHref);

    // 판매 탭 표에 바뀐 값이 보인다
    await page.goto("/my/activity?tab=sales");
    await expect(rowOf(page, prodName).getByText("단순 개봉", { exact: true })).toBeVisible();
  });

  await test.step("내 글만 보인다 — 헤더 줄 + 방금 등록한 글 한 줄 (다른 사용자 글은 없다)", async () => {
    await expect(page.getByRole("table").getByRole("row")).toHaveCount(2);
  });

  await test.step("검색 필터 — 카테고리는 대분류만 골라도 그 아래 전부, [상세 필터]의 상품상태", async () => {
    await page.goto(`/search?q=${encodeURIComponent(prodName)}`);
    // 등록한 글은 인텔 CPU(P01-Q01-R001). 대분류 PC주요부품(P01)을 고르고 적용
    // 필터는 칩 툴바 — 칩을 누르면 팝업
    const toolbar = page.getByRole("toolbar", { name: search.filter.title });
    await toolbar.getByRole("button", { name: search.filter.category, exact: true }).click();
    await page.getByRole("dialog").getByRole("button", { name: "PC주요부품" }).click();
    await page.getByRole("dialog").getByRole("button", { name: search.filter.apply, exact: true }).click();
    await expect(page).toHaveURL(/[?&]category=P01(&|$)/);
    await expect(toolbar.getByRole("button", { name: search.filter.categoryChip("PC주요부품") })).toBeVisible();
    await expect(rowOf(page, prodName)).toBeVisible();
    // 정렬은 칩 줄의 [정렬] 칩 — 고르면 바로, 걸린 필터는 그대로
    await toolbar.getByRole("button", { name: search.sort.label, exact: true }).click();
    await page.getByRole("dialog").getByRole("button", { name: search.sort.options.priceAsc }).click();
    await expect(page).toHaveURL(/[?&]sort=priceAsc/);
    await expect(page).toHaveURL(/[?&]category=P01(&|$)/);
    await expect(rowOf(page, prodName)).toBeVisible();
    // 등록 상태는 "단순 개봉"으로 고쳤다 → "미개봉"만이면 없음
    await toolbar.getByRole("button", { name: search.filter.detail, exact: true }).click();
    await page.getByLabel(search.filter.state).selectOption("sealed");
    await page.getByRole("dialog").getByRole("button", { name: search.filter.apply, exact: true }).click();
    await expect(page).toHaveURL(/[?&]state=sealed/);
    await expect(page.getByRole("table")).toHaveCount(0);
  });

  await test.step("검색 [내 판매] — 검색어는 그대로, 내 글만 (헤더 줄 + 한 줄)", async () => {
    await page.goto(`/search?q=${encodeURIComponent(prodName)}`);
    await page.getByRole("navigation", { name: search.scope.label }).getByRole("link", { name: search.scope.mine }).click();
    await expect(page).toHaveURL(/[?&]mine=1/);
    await expect(rowOf(page, prodName)).toBeVisible();
    await expect(page.getByRole("table").getByRole("row")).toHaveCount(2);
  });

  await test.step("내 판매글에서 상세 — 다른 화면처럼 보조 칸 (홈 | 내 판매글 | 상세)", async () => {
    // 앞 단계가 검색 [내 판매](/search?mine=1)에 머문 채라 내 활동내역 판매 탭(/my/activity?tab=sales)으로 다시 간다 — 그 화면의 주소가 기대값이다
    await page.goto("/my/activity?tab=sales");
    await rowOf(page, prodName).getByRole("link", { name: prodName }).click();
    await expect(page.locator('iframe[src^="/listings/"]')).toBeVisible();
    await expect(page).toHaveURL(/\/my\/activity\?tab=sales$/);
  });

  await test.step("주기능 칸을 닫으면 상세(보조)가 남아 주기능으로 올라온다 — 홈 | 상세 반반", async () => {
    // 주기능 닫기 = iframe 을 직접 담은 칸 밖에 있는 닫기 버튼 (보조 칸 닫기는 iframe 과 같은 칸 안)
    await page.locator(`xpath=//button[@aria-label="${common.tileClose}"][not(ancestor::div[./iframe])]`).click();
    await expect(page).toHaveURL(/\/listings\/[A-Za-z0-9]{1,20}\/\d{14}$/);
    await expect(page.locator("iframe")).toHaveCount(1);
    await expect(page.locator('iframe[src="/"]')).toBeVisible();
    await expect(page.getByText(prodName).first()).toBeVisible();
  });

  await test.step("로그아웃 후 주소창 칸(/login 전체 화면)에서 로그인해도 홈 전체 화면", async () => {
    await page.getByRole("button", { name: my.menu.label }).click();
    await page.getByRole("menuitem", { name: my.menu.logout }).click();
    await expect(page.getByRole("banner").getByRole("link", { name: home.login, exact: true })).toBeVisible();
    await page.goto("/login");
    await page.locator('input[name="loginId"]').fill(loginId);
    await page.locator('input[name="password"]').fill(password);
    await page.getByRole("button", { name: auth.login.submit, exact: true }).click();
    await expect(page.getByRole("button", { name: my.menu.label })).toBeVisible();
    await expect(page).toHaveURL(/\/$/);
    await expect(page.locator("iframe")).toHaveCount(0);
  });

  await test.step("상품마스터 선택 — 방금 만들어진 상품을 검색해 고르면 상품 칸이 채워지고 사진 없이도 등록된다 (같은 이름 글이 둘이 되므로 마지막 단계)", async () => {
    await page.goto("/listings/new");
    // 드롭다운: 누르면 목록이 열리고, 쳐서 거른 뒤 고른다
    await page.locator("#productPicker").fill(prodName);
    await page.getByRole("option", { name: new RegExp(prodName) }).click();
    await expect(page.locator("#productPicker")).toHaveValue(new RegExp(prodName));
    await expect(page.locator('input[name="prodName"]')).toHaveValue(prodName);
    await expect(page.locator('input[name="prodName"]')).toHaveAttribute("readonly", "");
    await page.locator("#prodState").selectOption("미개봉");
    await page.locator('input[name="salesUnitPrice"]').fill("900000");
    await page.locator('input[name="salesQuantity"]').fill("1");
    // 제공가능일 필수 (2026-10-27)
    await page.locator('input[name="deliveryDate"]').fill(new Date(Date.now() + 7 * 86_400_000).toISOString().slice(0, 10));
    const submit = page.getByRole("button", { name: listing.form.submit, exact: true });
    await expect(submit).toBeEnabled();
    await submit.click();
    await expect(page).toHaveURL(/\/listings\/[A-Za-z0-9]{1,20}\/\d{14}$/);
    await expect(page.getByText(prodName).first()).toBeVisible();
  });
});
