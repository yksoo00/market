import { expect, test, type Browser, type Page } from "@playwright/test";
import { admin } from "@/messages/admin";
import { buyBulk } from "@/messages/buyBulk";
import { auth } from "@/messages/auth";
import { cart } from "@/messages/cart";
import { listing } from "@/messages/listing";
import { my } from "@/messages/my";
import { search } from "@/messages/search";
import { signup } from "@/messages/signup";
import { trade } from "@/messages/trade";
import { xlsx } from "./support/xlsx";

// 이번 주 수동 테스트 체크리스트 1·2·5·6·7번 확인용 (3·4번은 checklist.spec.ts). 단계마다 사진을 E2E_SHOTS 에 남긴다
const password = "Test1234!@";
const shotsDir = process.env.E2E_SHOTS ?? "test-results/checklist";
const shot = (page: Page, name: string) => page.screenshot({ path: `${shotsDir}/${name}.png` });
const kstDay = (plusDays: number) => new Intl.DateTimeFormat("en-CA", { timeZone: "Asia/Seoul" }).format(new Date(Date.now() + plusDays * 86_400_000));
let seq = 0;
const newId = (prefix: string) => `${prefix}${Date.now().toString().slice(-8)}${seq++}`;
const phone = () => String(Math.floor(Math.random() * 1e8)).padStart(8, "0");

const checkButton = (page: Page, name: string) =>
  page.locator(`input[name="${name}"]`).locator("xpath=ancestor::div[.//button][1]").getByRole("button", { name: signup.form.check });

async function signUp(page: Page, loginId: string) {
  const p = phone();
  await page.goto("/signup/personal/form");
  await page.getByRole("button", { name: auth.verify.button }).click();
  await expect(page.getByText(signup.verify.done)).toBeVisible();
  await page.locator('input[name="name"]').fill("홍길동");
  await page.locator('input[name="loginId"]').fill(loginId);
  await checkButton(page, "loginId").click();
  await expect(page.getByText(signup.form.available.loginId)).toBeVisible();
  await page.locator('input[name="emailLocal"]').fill(loginId);
  await page.locator('input[name="password"]').fill(password);
  await page.locator('input[name="passwordConfirm"]').fill(password);
  await page.locator('input[name="phoneMid"]').fill(p.slice(0, 4));
  await page.locator('input[name="phoneLast"]').fill(p.slice(4, 8));
  await page.getByRole("checkbox", { name: signup.terms.all }).click();
  await page.getByRole("button", { name: signup.form.submit }).click();
  await expect(page.getByRole("dialog", { name: signup.result.title })).toBeVisible();
}

async function logIn(page: Page, loginId: string, pw = password) {
  await page.goto("/login");
  await page.locator('input[name="loginId"]').fill(loginId);
  await page.locator('input[name="password"]').fill(pw);
  await page.getByRole("button", { name: auth.login.submit, exact: true }).click();
}

async function loggedIn(page: Page, loginId: string) {
  await logIn(page, loginId);
  await expect(page.getByRole("button", { name: my.menu.label })).toBeVisible();
}

async function logOut(page: Page) {
  await page.getByRole("button", { name: my.menu.label }).click();
  await page.getByRole("menuitem", { name: my.menu.logout }).click();
  await expect(page.getByRole("button", { name: my.menu.label })).toBeHidden();
}

/** 새 사용자로 로그인한 창 하나 (두 사람이 동시에 움직이는 겹침 확인용) */
async function userPage(browser: Browser, prefix: string) {
  const context = await browser.newContext({ viewport: { width: 1280, height: 860 } });
  const page = await context.newPage();
  page.on("dialog", (d) => void d.accept());
  const id = newId(prefix);
  await signUp(page, id);
  await loggedIn(page, id);
  return { page, id };
}

/** 직접 입력으로 매물 등록 (단가·재고 지정) → 매물 주소 */
async function register(page: Page, prodName: string, price: string, stock: string) {
  await page.goto("/listings/new");
  await page.locator("#productPicker").click();
  await page.getByRole("option", { name: listing.form.master.manualOption }).click();
  await page.locator("#categoryPicker").click();
  await page.getByRole("button", { name: "PC주요부품" }).click();
  await page.getByRole("button", { name: "CPU/프로세서" }).click();
  await page.getByRole("button", { name: "인텔 CPU" }).click();
  await page.locator('input[name="prodBrand"]').fill("Dell");
  await page.locator('input[name="prodName"]').fill(prodName);
  await page.locator("#prodState").selectOption("미개봉");
  await page.locator('input[name="salesUnitPrice"]').fill(price);
  await photo(page);
  await page.locator('input[name="salesQuantity"]').fill(stock);
  await page.locator('input[name="deliveryDate"]').fill(kstDay(7));
  await page.getByRole("button", { name: listing.form.submit, exact: true }).click();
  await expect(page).toHaveURL(/\/listings\/UP\d{9}\/\d{14}$/);
  return new URL(page.url()).pathname;
}

async function photo(page: Page) {
  await page.locator('input[type="file"][accept*=".jpg"]').first().setInputFiles({
    name: "main.jpg",
    mimeType: "image/jpeg",
    buffer: Buffer.from([0xff, 0xd8, 0xff, 0xe0, 0, 0x10, 0x4a, 0x46, 0x49, 0x46, 0, 1]),
  });
  await expect(page.getByRole("status", { name: listing.form.uploading })).toBeHidden();
}

async function openPurchase(page: Page, listingPath: string) {
  await page.goto(listingPath);
  await page.getByRole("button", { name: listing.detail.buy, exact: true }).click();
  const dialog = page.getByRole("dialog", { name: trade.purchase.title });
  await expect(dialog).toBeVisible();
  return dialog;
}

test.beforeEach(async ({ page }) => {
  await page.setViewportSize({ width: 1280, height: 860 });
  page.on("dialog", (d) => void d.accept());
});

test("1 매물: 상태 3가지·제조년월일·사용기간·보증기간·대체품 자동, 수정, 검색 필터, 추가등록 메뉴 없음", async ({ page }) => {
  test.setTimeout(600_000);
  const seller = newId("e2ek1s");
  let path = "";
  const t = listing.form;

  await test.step("등록: 마스터 상품을 고르면 대체품이 채워지고 고칠 수 있다 (1d)", async () => {
    await signUp(page, seller);
    await loggedIn(page, seller);
    await page.goto("/listings/new");
    await page.locator("#productPicker").fill("5049273");
    await page.getByRole("option").filter({ hasText: "5049273" }).first().click();
    const replace = page.locator('input[name="replaceProd"]');
    await expect(replace).toHaveValue("FC HDD");
    await replace.fill("FC HDD 호환품");
    await expect(replace).toHaveValue("FC HDD 호환품");
    await shot(page, "1-대체품-자동");
  });

  await test.step("상품상태 3가지, 중고면 사용기간 칸, 제조년월일 (1a 1b)", async () => {
    const options = await page.locator("#prodState option").allTextContents();
    expect(options.filter((o) => o !== t.prodStatePlaceholder)).toEqual(Object.values(t.prodStateOptions));
    await expect(page.locator('input[name="usePeriod"]')).toHaveCount(0);
    await page.locator("#prodState").selectOption("중고");
    await expect(page.locator('input[name="usePeriod"]')).toBeVisible();
    await page.locator('input[name="usePeriod"]').fill("12");
    await page.locator('input[name="makeDate"]').fill(kstDay(-400));
  });

  await test.step("보증기간 13일은 오류, 14일은 통과하고 '…까지' 날짜 표시 (1c)", async () => {
    const days = page.locator('input[name="warrantyPeriod"]');
    await days.fill("13");
    await days.blur();
    await expect(page.getByText(listing.validation.warrantyPeriod)).toBeVisible();
    await shot(page, "1-보증13일-오류");
    await days.fill("14");
    await days.blur();
    await expect(page.getByText(listing.validation.warrantyPeriod)).toHaveCount(0);
    await expect(page.getByText(/^\d{4}-\d{2}-\d{2}까지$/)).toBeVisible();
    await shot(page, "1-보증14일-날짜");
  });

  await test.step("나머지 채워 등록", async () => {
    await page.locator('input[name="salesUnitPrice"]').fill("30000");
    await photo(page);
    await page.locator('input[name="salesQuantity"]').fill("3");
    await page.locator('input[name="deliveryDate"]').fill(kstDay(7));
    await page.getByRole("button", { name: t.submit, exact: true }).click();
    await expect(page).toHaveURL(/\/listings\/UP\d{9}\/\d{14}$/);
    path = new URL(page.url()).pathname;
    await shot(page, "1-등록후-상세");
  });

  await test.step("수정 화면에 같은 칸이 저장된 값으로 보이고, 고쳐 저장된다 (1e)", async () => {
    await page.goto(`${path}/edit`);
    await expect(page.locator("#prodState")).toHaveValue("중고");
    await expect(page.locator('input[name="usePeriod"]')).toHaveValue("12");
    await expect(page.locator('input[name="makeDate"]')).toHaveValue(kstDay(-400));
    await expect(page.locator('input[name="warrantyPeriod"]')).toHaveValue("14");
    await expect(page.locator('input[name="replaceProd"]')).toHaveValue("FC HDD 호환품");
    await page.locator('input[name="usePeriod"]').fill("24");
    await page.getByRole("button", { name: listing.edit.save, exact: true }).click();
    await expect(page).toHaveURL(new RegExp(`${path}$`));
    await page.goto(`${path}/edit`);
    await expect(page.locator('input[name="usePeriod"]')).toHaveValue("24");
  });

  await test.step("검색 필터: 상품상태·사용기간으로 걸러진다 (1f)", async () => {
    const q = encodeURIComponent("5049273");
    const count = async (extra: string) => {
      await page.goto(`/search?q=${q}${extra}`);
      await page.waitForLoadState("networkidle");
      return page.locator(`a[href="${path}"]`).count();
    };
    expect(await count("")).toBeGreaterThan(0);
    expect(await count("&state=sealed")).toBe(0);
    expect(await count("&maxUse=12")).toBe(0);
    expect(await count("&maxUse=24")).toBeGreaterThan(0);
    await shot(page, "1-검색필터-사용기간24");
  });

  await test.step("메뉴 어디에도 '추가등록' 없음 (1g)", async () => {
    await page.goto("/");
    await expect(page.getByText("추가등록")).toHaveCount(0);
    await page.getByRole("button", { name: /메뉴|앱/ }).first().click().catch(() => {});
    await expect(page.getByText("추가등록")).toHaveCount(0);
  });
});

test("2 로그인: 로그아웃 후 뒤로 가도 로그아웃 상태, 5번 틀리면 잠기고 맞는 비밀번호도 막힘", async ({ page }) => {
  test.setTimeout(300_000);
  const id = newId("e2ek2u");
  await signUp(page, id);
  await loggedIn(page, id);
  await page.goto("/my");
  await logOut(page);
  // 뒤로 가기로 로그인 때 보던 화면(/my)에 돌아가도 로그인 상태가 아니어야 한다
  await page.goBack();
  await page.waitForLoadState("load");
  await page.goto("/my");
  await expect(page.getByRole("button", { name: my.menu.label })).toHaveCount(0);
  await shot(page, "2-로그아웃-뒤로가기");

  for (let i = 0; i < 5; i++) {
    await logIn(page, id, "Wrong1234!@");
    await expect(page.locator("form").getByRole("alert").first()).toBeVisible();
  }
  await logIn(page, id);
  await expect(page.getByText(auth.login.errors.LOCKED)).toBeVisible();
  await expect(page.getByRole("button", { name: my.menu.label })).toHaveCount(0);
  await shot(page, "2-잠금");
});

test("5 겹침: 장바구니 30분, 단가 변경 중 구매 막힘, 재고 충돌, 거래 중 조건 잠금, 묶임 표시", async ({ browser }) => {
  test.setTimeout(900_000);
  const a = await userPage(browser, "e2ek5a");
  const b = await userPage(browser, "e2ek5b");
  const name = `겹침 ${Date.now().toString().slice(-8)}`;
  const path = await register(a.page, name, "10000", "5");

  await test.step("B 장바구니 담기 → 남은 시간 30분 기준 (5a)", async () => {
    await b.page.goto(`/search?q=${encodeURIComponent(name)}`);
    await b.page.getByRole("checkbox", { name: search.result.selectRow(name) }).first().check();
    await b.page.getByRole("button", { name: cart.add.button, exact: true }).first().click();
    const add = b.page.getByRole("dialog", { name: cart.add.dialog.title });
    await add.getByRole("button", { name: cart.add.dialog.submit(1), exact: true }).click();
    await expect(b.page.getByRole("dialog", { name: cart.add.doneTitle })).toBeVisible();
    await b.page.keyboard.press("Escape");
    await b.page.goto("/my/cart");
    await expect(b.page.getByText(/남은 시간 (29|30)분/).first()).toBeVisible();
    await shot(b.page, "5-장바구니-남은시간");
  });

  await test.step("B 구매창 연 채 A 가 단가 변경 → B 구매요청 막히고 새 단가 (5b)", async () => {
    const dialog = await openPurchase(b.page, path);
    await a.page.goto(`${path}/edit`);
    await a.page.locator('input[name="salesUnitPrice"]').fill("11000");
    await a.page.getByRole("button", { name: listing.edit.save, exact: true }).click();
    await expect(a.page).toHaveURL(new RegExp(`${path}$`));
    await dialog.getByRole("button", { name: trade.purchase.submit, exact: true }).click();
    await expect(b.page.getByText(new RegExp(`${trade.errors.TRADE_PRICE_CHANGED}|${trade.purchase.priceRefreshed}`)).first()).toBeVisible();
    await expect(dialog.getByText("11,000").first()).toBeVisible();
    await shot(b.page, "5-단가변경-구매막힘");
    await b.page.keyboard.press("Escape");
  });

  await test.step("A 수정창 연 채 B 구매 → A 재고 고쳐 저장하면 충돌 안내 (5c)", async () => {
    await a.page.goto(`${path}/edit`);
    await expect(a.page.locator('input[name="salesQuantity"]')).toBeVisible();
    const dialog = await openPurchase(b.page, path);
    await dialog.locator('input[name="orderQuantity"]').fill("2");
    await dialog.getByRole("button", { name: trade.purchase.submit, exact: true }).click();
    await expect(b.page.getByRole("dialog", { name: trade.purchase.doneTitle })).toBeVisible();
    await b.page.keyboard.press("Escape");
    // 충돌 검사는 남은 재고(stockQuantity) 칸에만 걸린다 — 판매수량은 덮어써도 거래가 사라지지 않는다
    await a.page.locator('input[name="stockQuantity"]').fill("9");
    await a.page.getByRole("button", { name: listing.edit.save, exact: true }).click();
    await expect(a.page.getByText(listing.errors.LISTING_STOCK_CHANGED)).toBeVisible();
    await shot(a.page, "5-재고충돌");
  });

  await test.step("구매요청이 있는 매물: 상품명·상태·제공가능일은 막히고 단가·설명은 된다 (5d)", async () => {
    const tryEdit = async (fill: () => Promise<void>) => {
      await a.page.goto(`${path}/edit`);
      await expect(a.page.locator('input[name="salesQuantity"]')).toBeVisible();
      await fill();
      await a.page.getByRole("button", { name: listing.edit.save, exact: true }).click();
    };
    await tryEdit(() => a.page.locator('input[name="prodName"]').fill(`${name} 바꿈`));
    await expect(a.page.getByText(/상품을 바꿀 수 없/).first()).toBeVisible();
    await shot(a.page, "5-상품명-잠금");
    await tryEdit(async () => {
      await a.page.locator("#prodState").selectOption("단순 개봉");
    });
    await expect(a.page.getByText(/바꿀 수 없/).first()).toBeVisible();
    await tryEdit(() => a.page.locator('input[name="deliveryDate"]').fill(kstDay(9)));
    await expect(a.page.getByText(/바꿀 수 없/).first()).toBeVisible();
    await tryEdit(() => a.page.locator('input[name="salesUnitPrice"]').fill("10500"));
    await expect(a.page).toHaveURL(new RegExp(`${path}$`));
    await tryEdit(() => a.page.locator('textarea[name="description"]').fill("설명 바꿈"));
    await expect(a.page).toHaveURL(new RegExp(`${path}$`));
  });

  await test.step("내 판매글 재고 옆 '묶임 N', 폰 폭에서도 (5e)", async () => {
    await a.page.goto("/my/activity?tab=sales");
    await expect(a.page.getByText(trade.held.label(3)).filter({ visible: true }).first()).toBeVisible();
    await shot(a.page, "5-묶임-넓은화면");
    await a.page.setViewportSize({ width: 390, height: 844 });
    await a.page.reload();
    await expect(a.page.getByText(trade.held.label(3)).filter({ visible: true }).first()).toBeVisible();
    await shot(a.page, "5-묶임-폰");
  });
});

test("6 공개 키: 주소는 UP…, 내 매물만 수정·삭제, 응답에 로그인 아이디 없음, 검색 2페이지", async ({ browser }) => {
  test.setTimeout(600_000);
  const a = await userPage(browser, "e2ek6a");
  const name = `공개키 ${Date.now().toString().slice(-8)}`;
  const path = await register(a.page, name, "10000", "5");

  await test.step("매물 주소가 /listings/UP…/… (6b), 내 매물엔 수정·삭제 (6c)", async () => {
    expect(path).toMatch(/^\/listings\/UP\d{9}\/\d{14}$/);
    await a.page.goto(path);
    await expect(a.page.getByRole("link", { name: listing.detail.edit }).or(a.page.getByRole("button", { name: listing.detail.edit })).first()).toBeVisible();
    await expect(a.page.getByRole("button", { name: listing.detail.remove })).toBeVisible();
    await shot(a.page, "6-내매물-수정삭제");
  });

  const b = await userPage(browser, "e2ek6b");
  await test.step("남의 매물엔 수정·삭제 없음 (6c), 목록·상세 응답에 판매자 로그인 아이디 없음 (6d)", async () => {
    const bodies: string[] = [];
    b.page.on("response", async (r) => {
      if (r.url().includes("/api/v1/listings")) bodies.push(await r.text().catch(() => ""));
    });
    await b.page.goto(`/search?q=${encodeURIComponent(name)}`);
    await expect(b.page.getByText(name).first()).toBeVisible();
    await b.page.goto(path);
    await expect(b.page.getByRole("button", { name: listing.detail.buy, exact: true })).toBeVisible();
    await expect(b.page.getByRole("button", { name: listing.detail.remove })).toHaveCount(0);
    await expect(b.page.getByRole("link", { name: listing.detail.edit, exact: true })).toHaveCount(0);
    await shot(b.page, "6-남의매물");
    expect(bodies.length).toBeGreaterThan(0);
    for (const body of bodies) expect(body).not.toContain(a.id);
  });

  await test.step("검색 결과 2페이지로 넘어간다 (6f)", async () => {
    await b.page.goto("/search");
    await b.page.goto("/search?page=2");
    await expect(b.page.locator('a[href^="/listings/UP"]').first()).toBeVisible();
    await shot(b.page, "6-검색-2페이지");
  });
});

test("7 기타: 일반 계정은 [관리자] 없고 /admin 막힘, 신뢰 온도 36.5℃, 홈에 인기 검색 없음", async ({ page }) => {
  test.setTimeout(300_000);
  const id = newId("e2ek7u");
  await signUp(page, id);
  await loggedIn(page, id);
  await page.goto("/");
  await expect(page.getByText("인기 검색")).toHaveCount(0);
  await expect(page.getByRole("link", { name: admin.headerLink, exact: true })).toHaveCount(0);
  await shot(page, "7-홈");
  await page.getByRole("button", { name: my.menu.label }).click();
  await expect(page.getByText(/36\.5\s*℃/).first()).toBeVisible();
  await shot(page, "7-신뢰온도");
  await page.keyboard.press("Escape");
  await page.goto("/admin");
  await expect(page.getByText(admin.forbidden)).toBeVisible();
  await shot(page, "7-admin-막힘");
});

test("6e 엑셀 대량구매: 양식 올리기 → 매물 맞춤 → 장바구니 담기 → 장바구니에서 구매", async ({ browser }) => {
  test.setTimeout(600_000);
  const a = await userPage(browser, "e2ek6s");
  const name = `대량 ${Date.now().toString().slice(-8)}`;
  await register(a.page, name, "10000", "5");
  const b = await userPage(browser, "e2ek6c");
  const page = b.page;

  await test.step("엑셀 올리면 그 매물로 맞춰지고 담긴다", async () => {
    await page.goto("/buy/bulk");
    const file = xlsx([
      ["상품명*", "제조사", "분류번호", "상품ID", "수량*", "납품희망일*", "요청사항"],
      [name, "Dell", null, null, "1", kstDay(10), null],
    ]);
    await page.locator('input[type="file"][accept=".xlsx"]').setInputFiles({
      name: "bulk.xlsx",
      mimeType: "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
      buffer: file,
    });
    await expect(page.getByText(name).first()).toBeVisible();
    await shot(page, "6e-대량구매-맞춤");
    await page.getByRole("button", { name: buyBulk.actions.commitAll(1) }).click();
    await expect(page.getByText(buyBulk.done(1))).toBeVisible();
    await shot(page, "6e-대량구매-담김");
  });

  await test.step("장바구니에서 그 줄을 골라 [구매] → 구매요청", async () => {
    await page.goto("/my/cart");
    const card = page.locator("main ul > li").filter({ hasText: name });
    await expect(card).toHaveCount(1);
    await card.getByRole("checkbox", { name: cart.page.selectRow(name) }).check();
    await page.getByRole("button", { name: search.result.buy, exact: true }).first().click();
    const dialog = page.getByRole("dialog", { name: trade.purchase.title });
    await dialog.getByRole("button", { name: trade.purchase.submit, exact: true }).click();
    await expect(page.getByRole("dialog", { name: trade.purchase.doneTitle })).toBeVisible();
    await page.keyboard.press("Escape");
    await page.goto("/my/activity?tab=purchases");
    await expect(page.getByRole("table").getByRole("row").filter({ hasText: name }).getByText(trade.list.stats.requested)).toBeVisible();
    await shot(page, "6e-대량구매-구매요청");
  });
});
