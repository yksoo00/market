import { expect, test, type Browser, type Page } from "@playwright/test";
import { auth } from "@/messages/auth";
import { listing } from "@/messages/listing";
import { my } from "@/messages/my";
import { search } from "@/messages/search";
import { signup } from "@/messages/signup";
import { trade } from "@/messages/trade";

// 무료나눔 (이슈 44): 토글로 0원 등록 → 목록·상세 배지, 견적 없음, [나눔 받기] → 구매자엔 [거래완료] 없음 → 판매자가 거래완료 → 구매자 거래이력
const password = "Test1234!@";
const shotsDir = process.env.E2E_SHOTS ?? "test-results/free-share";
const shot = (page: Page, name: string) => page.screenshot({ path: `${shotsDir}/${name}.png` });
const kstDay = (plusDays: number) => new Intl.DateTimeFormat("en-CA", { timeZone: "Asia/Seoul" }).format(new Date(Date.now() + plusDays * 86_400_000));
let seq = 0;
const newId = (prefix: string) => `${prefix}${Date.now().toString().slice(-8)}${seq++}`;
const phone = () => String(Math.floor(Math.random() * 1e8)).padStart(8, "0");

async function signUp(page: Page, loginId: string) {
  const p = phone();
  await page.goto("/signup/personal/form");
  await page.getByRole("button", { name: auth.verify.button }).click();
  await expect(page.getByText(signup.verify.done)).toBeVisible();
  await page.locator('input[name="name"]').fill("홍길동");
  await page.locator('input[name="loginId"]').fill(loginId);
  await page
    .locator('input[name="loginId"]')
    .locator("xpath=ancestor::div[.//button][1]")
    .getByRole("button", { name: signup.form.check })
    .click();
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

/** 새 사용자로 로그인한 창 하나 */
async function userPage(browser: Browser, prefix: string) {
  const context = await browser.newContext({ viewport: { width: 1280, height: 860 } });
  const page = await context.newPage();
  page.on("dialog", (d) => void d.accept());
  const id = newId(prefix);
  await signUp(page, id);
  await page.goto("/login");
  await page.locator('input[name="loginId"]').fill(id);
  await page.locator('input[name="password"]').fill(password);
  await page.getByRole("button", { name: auth.login.submit, exact: true }).click();
  await expect(page.getByRole("button", { name: my.menu.label })).toBeVisible();
  return page;
}

test("무료나눔: 토글 등록 → 배지·견적 없음 → 나눔 받기 → 판매자 거래완료 → 거래이력", async ({ browser }) => {
  test.setTimeout(600_000);
  const seller = await userPage(browser, "e2efs");
  const buyer = await userPage(browser, "e2efb");
  const prodName = `나눔 ${Date.now().toString().slice(-8)}`;

  let path = "";
  await test.step("등록: [무료나눔] 토글을 켜면 단가 0 고정, 끄면 빈 칸", async () => {
    await seller.goto("/listings/new");
    await seller.locator("#productPicker").click();
    await seller.getByRole("option", { name: listing.form.master.manualOption }).click();
    await seller.locator("#categoryPicker").click();
    await seller.getByRole("button", { name: "PC주요부품" }).click();
    await seller.getByRole("button", { name: "CPU/프로세서" }).click();
    await seller.getByRole("button", { name: "인텔 CPU" }).click();
    await seller.locator('input[name="prodBrand"]').fill("Dell");
    await seller.locator('input[name="prodName"]').fill(prodName);
    await seller.locator("#prodState").selectOption("미개봉");
    const price = seller.locator('input[name="salesUnitPrice"]');
    const toggle = seller.getByRole("button", { name: listing.form.freeShareToggle, exact: true });
    await price.fill("5000");
    await toggle.click();
    await expect(price).toHaveValue("0");
    await expect(price).toHaveAttribute("readonly", "");
    await expect(toggle).toHaveAttribute("aria-pressed", "true");
    await toggle.click();
    await expect(price).toHaveValue("");
    await toggle.click();
    await shot(seller, "1-등록-토글");
    await seller.locator('input[type="file"][accept*=".jpg"]').first().setInputFiles({
      name: "main.jpg",
      mimeType: "image/jpeg",
      buffer: Buffer.from([0xff, 0xd8, 0xff, 0xe0, 0, 0x10, 0x4a, 0x46, 0x49, 0x46, 0, 1]),
    });
    await expect(seller.getByRole("status", { name: listing.form.uploading })).toBeHidden();
    await seller.locator('input[name="salesQuantity"]').fill("3");
    await seller.locator('input[name="deliveryDate"]').fill(kstDay(7));
    await seller.getByRole("button", { name: listing.form.submit, exact: true }).click();
    await expect(seller).toHaveURL(/\/listings\/UP\d{9}\/\d{14}$/);
    path = new URL(seller.url()).pathname;
  });

  await test.step("검색 목록: 단가 자리에 무료나눔 배지, [무료나눔만] 칩", async () => {
    // 가격 팝업에 최소값을 적어 둔 채 [무료나눔만] → 팝업이 닫히고 maxPrice=0 만 걸린다
    await buyer.goto(`/search?q=${encodeURIComponent(prodName)}`);
    await buyer.getByRole("button", { name: search.filter.price, exact: true }).click();
    await buyer.getByRole("textbox", { name: search.filter.priceMin }).fill("1000");
    await buyer.getByRole("button", { name: search.filter.freeShareOnly, exact: true }).click();
    await expect(buyer.getByRole("textbox", { name: search.filter.priceMin })).toHaveCount(0);
    await expect(buyer).toHaveURL(/maxPrice=0/);
    await expect(buyer).not.toHaveURL(/minPrice=/);
    const row = buyer.getByRole("row").filter({ hasText: prodName });
    await expect(row.getByText(listing.freeShare, { exact: true })).toBeVisible();
    await shot(buyer, "2-검색-배지");
  });

  await test.step("상세: 상품명 옆·단가 배지, [견적 요청] 없음, [나눔 받기]", async () => {
    await buyer.goto(path);
    await expect(buyer.getByText(listing.freeShare, { exact: true })).toHaveCount(2);
    await expect(buyer.getByRole("button", { name: listing.detail.quote, exact: true })).toHaveCount(0);
    await shot(buyer, "3-상세");
    await buyer.getByRole("button", { name: listing.detail.freeShareBuy, exact: true }).click();
    const dialog = buyer.getByRole("dialog", { name: trade.purchase.title });
    await expect(dialog).toBeVisible();
    await dialog.getByRole("button", { name: trade.purchase.submit, exact: true }).click();
    await expect(buyer.getByRole("dialog", { name: trade.purchase.freeDoneTitle })).toBeVisible();
    await shot(buyer, "4-나눔-요청-완료");
  });

  await test.step("구매자: 진행 중 줄에 [거래완료] 없이 [취소]만", async () => {
    await buyer.goto("/my/activity?tab=purchases");
    await expect(buyer.getByText(prodName).first()).toBeVisible();
    await expect(buyer.getByRole("button", { name: trade.list.completeAria(prodName) })).toHaveCount(0);
    await shot(buyer, "5-구매자-거래완료-없음");
  });

  await test.step("판매자: 받은 요청에서 [거래완료] → 구매자 거래이력에 1줄", async () => {
    await seller.goto("/my/activity?tab=requests");
    const complete = seller.getByRole("button", { name: trade.list.completeAria(prodName) });
    await expect(complete).toBeVisible();
    await shot(seller, "6-판매자-거래완료");
    await complete.click();
    await expect(complete).toHaveCount(0);
    await buyer.goto("/my/history");
    await expect(buyer.getByText(prodName).first()).toBeVisible();
    await shot(buyer, "7-구매자-거래이력");
  });
});
