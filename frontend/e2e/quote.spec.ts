import { expect, test, type Page } from "@playwright/test";
import { auth } from "@/messages/auth";
import { listing } from "@/messages/listing";
import { my } from "@/messages/my";
import { search } from "@/messages/search";
import { signup } from "@/messages/signup";
import { trade } from "@/messages/trade";

// 견적 흐름: 판매자 등록(단가 10000) → 구매자 검색 결과에서 [견적 요청](희망단가 9000) → 판매자 받은 구매요청에서 [수락]
// → 매물 단가는 그대로(수락 단가는 이 거래 안에서만), 수량은 구매자 몫으로 묶임 → 구매자 [취소]/[구매]. 가입이 2번(판매자·구매자)
const password = "Test1234!@";
const t = trade.list;
const q = trade.quote;

const checkButton = (page: Page, name: string) =>
  page.locator(`input[name="${name}"]`).locator("xpath=ancestor::div[.//button][1]").getByRole("button", { name: signup.form.check });

async function signUp(page: Page, loginId: string, phone8: string) {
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
  await page.locator('input[name="phoneMid"]').fill(phone8.slice(0, 4));
  await page.locator('input[name="phoneLast"]').fill(phone8.slice(4, 8));
  await page.getByRole("checkbox", { name: signup.terms.all }).click();
  await page.getByRole("button", { name: signup.form.submit }).click();
  await expect(page.getByRole("dialog", { name: signup.result.title })).toBeVisible();
}

async function logIn(page: Page, loginId: string) {
  await page.goto("/login");
  await page.locator('input[name="loginId"]').fill(loginId);
  await page.locator('input[name="password"]').fill(password);
  await page.getByRole("button", { name: auth.login.submit, exact: true }).click();
  await expect(page.getByRole("button", { name: my.menu.label })).toBeVisible();
}

async function logOut(page: Page) {
  await page.getByRole("button", { name: my.menu.label }).click();
  await page.getByRole("menuitem", { name: my.menu.logout }).click();
  await expect(page.getByRole("button", { name: my.menu.label })).toBeHidden();
}

test("견적 요청 → 판매자 수락(매물 단가 그대로·수량 묶임) → 구매자 [취소] 후 다시 → [구매]", async ({ page }) => {
  const stamp = Date.now().toString().slice(-8);
  const seller = `e2eqs${stamp}`;
  const buyer = `e2eqb${stamp}`;
  const prodName = `E2E 견적 ${stamp}`;
  // 견적 때 보낸 납품희망일 — 수락된 줄의 [구매] 모달 기본값이어야 한다 (매물의 납기일이 아니라)
  const wanted = new Intl.DateTimeFormat("en-CA", { timeZone: "Asia/Seoul" }).format(new Date(Date.now() + 10 * 86_400_000));
  let listingPath = "";
  page.on("dialog", (d) => void d.accept());

  await test.step("판매자 가입·로그인·등록 (단가 10000, 재고 5)", async () => {
    await signUp(page, seller, stamp);
    await logIn(page, seller);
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
    await page.locator('input[name="salesUnitPrice"]').fill("10000");
    await page.locator('input[type="file"][accept*=".jpg"]').setInputFiles({
      name: "main.jpg",
      mimeType: "image/jpeg",
      buffer: Buffer.from([0xff, 0xd8, 0xff, 0xe0, 0, 0x10, 0x4a, 0x46, 0x49, 0x46, 0, 1]),
    });
    await expect(page.getByRole("status", { name: listing.form.uploading })).toBeHidden();
    await page.locator('input[name="salesQuantity"]').fill("5");
    // 제공가능일 필수 (2026-10-27)
    await page.locator('input[name="deliveryDate"]').fill(new Date(Date.now() + 7 * 86_400_000).toISOString().slice(0, 10));
    await page.getByRole("button", { name: listing.form.submit, exact: true }).click();
    await expect(page).toHaveURL(/\/listings\/UP\d{9}\/\d{14}$/);
    listingPath = new URL(page.url()).pathname;
    await logOut(page);
  });

  await test.step("구매자: 검색 결과에서 체크 → [견적 요청] → 희망단가 9000", async () => {
    await signUp(page, buyer, String((Number(stamp) + 1) % 100_000_000).padStart(8, "0"));
    await logIn(page, buyer);
    await page.goto(`/search?q=${encodeURIComponent(prodName)}`);
    const row = page.getByRole("table").getByRole("row").filter({ hasText: prodName });
    await row.getByRole("checkbox", { name: search.result.selectRow(prodName) }).check();
    await page.getByRole("button", { name: search.result.quote, exact: true }).first().click();
    const dialog = page.getByRole("dialog", { name: q.title });
    await expect(dialog.getByText(prodName)).toBeVisible();
    const price = dialog.locator('input[name="items.0.orderUnitPrice"]');
    const submit = dialog.getByRole("button", { name: q.submit(1) });
    // 등록단가보다 비싸면 막힌다
    await price.fill("10001");
    await price.blur();
    await expect(dialog.getByText(q.validation.priceRange(10000))).toBeVisible();
    await expect(submit).toBeDisabled();
    await price.fill("9000");
    await dialog.locator('input[name="items.0.reqDeliDate"]').fill(wanted);
    await expect(submit).toBeEnabled();
    await submit.click();
    await expect(page.getByRole("dialog", { name: q.doneTitle })).toBeVisible();
    await page.keyboard.press("Escape");
  });

  await test.step("구매자 내 구매목록: 견적요청 줄 (등록단가 → 희망단가), [취소] 만", async () => {
    await page.goto("/my/activity?tab=purchases");
    const row = page.getByRole("table").getByRole("row").filter({ hasText: prodName });
    await expect(row.getByText(t.stats.quoteRequested)).toBeVisible();
    await expect(row).toContainText("9,000");
    await expect(page.getByRole("button", { name: t.cancelAria(prodName) })).toBeVisible();
    await expect(page.getByRole("button", { name: t.buyAria(prodName) })).toHaveCount(0);
    await logOut(page);
  });

  await test.step("판매자 받은 구매요청: [수락] → 매물 단가는 그대로 10000, 수락한 줄엔 [취소]", async () => {
    await logIn(page, seller);
    await page.goto("/my/activity?tab=requests");
    await page.getByRole("button", { name: t.acceptAria(prodName) }).click();
    const row = page.getByRole("table").getByRole("row").filter({ hasText: prodName });
    await expect(row.getByText(t.stats.quoteAccepted)).toBeVisible();
    // 답한 뒤엔 수락·거절 버튼이 없다 (두 번 누를 수 없음)
    await expect(page.getByRole("button", { name: t.acceptAria(prodName) })).toHaveCount(0);
    // 수락 단가는 이 거래 안에서만 쓴다 — 매물 단가는 그대로 (다른 구매자가 그 값으로 못 산다)
    await page.goto(listingPath);
    await expect(page.getByText("10,000").first()).toBeVisible();
    await expect(page.getByText("9,000")).toHaveCount(0);
    await logOut(page);
  });

  await test.step("구매자: 수락된 줄엔 [구매]·[취소] — [취소]하면 줄이 지워지고 수량이 풀리며, 다시 견적·수락한다", async () => {
    await logIn(page, buyer);
    await page.goto("/my/activity?tab=purchases");
    await expect(page.getByRole("button", { name: t.buyAria(prodName) })).toBeVisible();
    await page.getByRole("button", { name: t.cancelAria(prodName) }).click();
    await expect(page.getByRole("table").getByRole("row").filter({ hasText: prodName })).toHaveCount(0);
    // 다시 견적 → 판매자 수락. 재고 5를 전부 견적한다 — 수락되면 남은 재고 0 이어도 [구매]가 막히지 않아야 한다 (2026-12-04 문의)
    await page.goto(`/search?q=${encodeURIComponent(prodName)}`);
    await page.getByRole("checkbox", { name: search.result.selectRow(prodName) }).first().check();
    await page.getByRole("button", { name: search.result.quote, exact: true }).first().click();
    const quoteDialog = page.getByRole("dialog", { name: q.title });
    await quoteDialog.locator('input[name="items.0.orderUnitPrice"]').fill("9000");
    await quoteDialog.locator('input[name="items.0.orderQuantity"]').fill("5");
    await quoteDialog.getByRole("button", { name: q.submit(1), exact: true }).click();
    await expect(page.getByRole("dialog", { name: q.doneTitle })).toBeVisible();
    await page.keyboard.press("Escape");
    await logOut(page);
  });

  await test.step("판매자: [조정] 9500·납품희망일 → 응답 대기, 구매자: [수락]", async () => {
    await logIn(page, seller);
    await page.goto("/my/activity?tab=requests");
    await page.getByRole("button", { name: t.adjustAria(prodName) }).click();
    const dialog = page.getByRole("dialog", { name: trade.adjust.title });
    const send = dialog.getByRole("button", { name: trade.adjust.submit });
    // 아무것도 안 바꾸면 보낼 수 없다
    await expect(send).toBeDisabled();
    await dialog.locator('input[name="orderUnitPrice"]').fill("9500");
    await dialog.locator('input[name="reqDeliDate"]').fill(wanted);
    await expect(send).toBeEnabled();
    await send.click();
    await expect(dialog).toBeHidden();
    const row = page.getByRole("table").getByRole("row").filter({ hasText: prodName });
    await expect(row).toContainText("9,500");
    await expect(row.getByText(t.adjustCount(1))).toBeVisible();
    await expect(row.getByText(t.waiting)).toBeVisible();
    await expect(page.getByRole("button", { name: t.acceptAria(prodName) })).toHaveCount(0);
    await logOut(page);
    await logIn(page, buyer);
    await page.goto("/my/activity?tab=purchases");
    await page.getByRole("button", { name: t.acceptAria(prodName) }).click();
    await expect(page.getByRole("table").getByRole("row").filter({ hasText: prodName }).getByText(t.stats.quoteAccepted)).toBeVisible();
    await logOut(page);
  });

  await test.step("구매자: 회신 완료 줄의 [구매] → 구매 모달 → 구매요청", async () => {
    await logIn(page, buyer);
    await page.goto("/my/activity?tab=purchases");
    await page.getByRole("button", { name: t.buyAria(prodName) }).click();
    const dialog = page.getByRole("dialog", { name: trade.purchase.title });
    await expect(dialog).toBeVisible();
    // 남은 재고 0 — 수락 때 묶인 5개로 산다. 재고 부족 안내가 아니라 폼이 열린다
    await expect(dialog.getByText(trade.purchase.blocked.lowStock)).toHaveCount(0);
    // 수락된 수량·단가 그대로 — 수량 칸은 읽기 전용, 금액은 수락 단가
    await expect(dialog.locator('input[name="orderQuantity"]')).toHaveAttribute("readonly", "");
    await expect(dialog.locator('input[name="orderQuantity"]')).toHaveValue("5");
    await expect(dialog.getByText("9,500").first()).toBeVisible();
    // 견적 때 보낸 납품희망일이 그대로 기본값 (바꾸지 않고 구매)
    await expect(dialog.locator('input[name="reqDeliDate"]')).toHaveValue(wanted);
    await dialog.getByRole("button", { name: trade.purchase.submit, exact: true }).click();
    await expect(page.getByRole("dialog", { name: trade.purchase.doneTitle })).toBeVisible();
    await page.keyboard.press("Escape");
    // 새 줄이 아니라 그 견적 줄이 구매요청으로 이어진다(견적서 한 건 = 한 행). 단가는 수락된 9500
    await expect(page.getByRole("table").getByRole("row").filter({ hasText: prodName })).toHaveCount(1);
    const bought = page.getByRole("table").getByRole("row").filter({ hasText: prodName }).filter({ hasText: t.stats.requested });
    await expect(bought).toHaveCount(1);
    await expect(bought).toContainText("9,500");
  });
});

// 거절 흐름: 거절된 견적 줄은 [구매] 없이 [재요청]·[취소]. 재요청은 같은 줄을 견적요청으로 되돌리고(새 줄 없음), 취소하면 줄이 지워진다
test("견적 요청 → 판매자 거절 → 구매자 [재요청] → 다시 거절 → [취소]", async ({ page }) => {
  const stamp = Date.now().toString().slice(-8);
  const seller = `e2eqs${stamp}`;
  const buyer = `e2eqb${stamp}`;
  const prodName = `E2E 거절 ${stamp}`;
  page.on("dialog", (d) => void d.accept());
  const buyerRow = () => page.getByRole("table").getByRole("row").filter({ hasText: prodName });

  const sellerRejects = async () => {
    await logIn(page, seller);
    await page.goto("/my/activity?tab=requests");
    await page.getByRole("button", { name: t.rejectAria(prodName) }).click();
    await expect(buyerRow().getByText(t.stats.quoteRejected)).toBeVisible();
    // 답한 뒤엔 판매자에게 버튼이 없다
    await expect(page.getByRole("button", { name: t.rejectAria(prodName) })).toHaveCount(0);
    await logOut(page);
  };

  await test.step("판매자 가입·등록 (단가 10000, 재고 5)", async () => {
    await signUp(page, seller, stamp);
    await logIn(page, seller);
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
    await page.locator('input[name="salesUnitPrice"]').fill("10000");
    await page.locator('input[type="file"][accept*=".jpg"]').setInputFiles({
      name: "main.jpg",
      mimeType: "image/jpeg",
      buffer: Buffer.from([0xff, 0xd8, 0xff, 0xe0, 0, 0x10, 0x4a, 0x46, 0x49, 0x46, 0, 1]),
    });
    await expect(page.getByRole("status", { name: listing.form.uploading })).toBeHidden();
    await page.locator('input[name="salesQuantity"]').fill("5");
    // 제공가능일 필수 (2026-10-27)
    await page.locator('input[name="deliveryDate"]').fill(new Date(Date.now() + 7 * 86_400_000).toISOString().slice(0, 10));
    await page.getByRole("button", { name: listing.form.submit, exact: true }).click();
    await expect(page).toHaveURL(/\/listings\/UP\d{9}\/\d{14}$/);
    await logOut(page);
  });

  await test.step("구매자: 견적 요청 (희망단가 9000)", async () => {
    await signUp(page, buyer, String((Number(stamp) + 1) % 100_000_000).padStart(8, "0"));
    await logIn(page, buyer);
    await page.goto(`/search?q=${encodeURIComponent(prodName)}`);
    const row = page.getByRole("table").getByRole("row").filter({ hasText: prodName });
    await row.getByRole("checkbox", { name: search.result.selectRow(prodName) }).check();
    await page.getByRole("button", { name: search.result.quote, exact: true }).first().click();
    const dialog = page.getByRole("dialog", { name: q.title });
    await dialog.locator('input[name="items.0.orderUnitPrice"]').fill("9000");
    await dialog.getByRole("button", { name: q.submit(1) }).click();
    await expect(page.getByRole("dialog", { name: q.doneTitle })).toBeVisible();
    await page.keyboard.press("Escape");
    await logOut(page);
  });

  await test.step("판매자 [거절]", sellerRejects);

  await test.step("구매자: 거절됨 줄은 [재요청]·[취소]만, [구매] 없음", async () => {
    await logIn(page, buyer);
    await page.goto("/my/activity?tab=purchases");
    await expect(buyerRow().getByText(t.stats.quoteRejected)).toBeVisible();
    await expect(page.getByRole("button", { name: t.requoteAria(prodName) })).toBeVisible();
    await expect(page.getByRole("button", { name: t.cancelAria(prodName) })).toBeVisible();
    await expect(page.getByRole("button", { name: t.buyAria(prodName) })).toHaveCount(0);
  });

  await test.step("구매자 [재요청] → 희망단가 8000 → 같은 줄이 견적요청으로 돌아간다 (새 줄 없음)", async () => {
    await page.getByRole("button", { name: t.requoteAria(prodName) }).click();
    const dialog = page.getByRole("dialog", { name: q.title });
    await dialog.locator('input[name="items.0.orderUnitPrice"]').fill("8000");
    await dialog.getByRole("button", { name: q.submit(1) }).click();
    await expect(page.getByRole("dialog", { name: q.doneTitle })).toBeVisible();
    await page.keyboard.press("Escape");
    await expect(buyerRow()).toHaveCount(1);
    await expect(buyerRow().getByText(t.stats.quoteRequested)).toBeVisible();
    await expect(buyerRow()).toContainText("8,000");
    await logOut(page);
  });

  await test.step("판매자 다시 [거절]", sellerRejects);

  await test.step("구매자 [취소] → 줄이 지워진다", async () => {
    await logIn(page, buyer);
    await page.goto("/my/activity?tab=purchases");
    await page.getByRole("button", { name: t.cancelAria(prodName) }).click();
    await expect(buyerRow()).toHaveCount(0);
  });
});
