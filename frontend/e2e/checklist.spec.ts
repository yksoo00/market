import { expect, test, type Page } from "@playwright/test";
import { auth } from "@/messages/auth";
import { listing } from "@/messages/listing";
import { my } from "@/messages/my";
import { search } from "@/messages/search";
import { signup } from "@/messages/signup";
import { trade } from "@/messages/trade";

// 이번 주 수동 테스트 체크리스트 3번(견적 조정)·4번(거래이력·진행 내역)을 한 흐름으로 확인한다.
// 단계마다 화면 사진을 E2E_SHOTS 폴더에 남긴다 (없으면 test-results 아래). 큰 변경 뒤 회귀 확인용
const password = "Test1234!@";
const t = trade.list;
const q = trade.quote;
const a = trade.adjust;
const shotsDir = process.env.E2E_SHOTS ?? "test-results/checklist";
let shotNo = 0;
const shot = (page: Page, name: string) =>
  page.screenshot({ path: `${shotsDir}/${String(++shotNo).padStart(2, "0")}-${name}.png`, fullPage: false });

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

const kstDay = (plusDays: number) => new Intl.DateTimeFormat("en-CA", { timeZone: "Asia/Seoul" }).format(new Date(Date.now() + plusDays * 86_400_000));
/** 지금 한국 시각 "YYYY-MM-DD HH" — 정시 경계를 넘을 수 있어 한 시간 전도 같이 */
const kstHours = () =>
  [0, -3_600_000].map((d) =>
    new Intl.DateTimeFormat("sv-SE", { timeZone: "Asia/Seoul", year: "numeric", month: "2-digit", day: "2-digit", hour: "2-digit", hourCycle: "h23" })
      .format(new Date(Date.now() + d)),
  );

async function quote(page: Page, prodName: string, price: string, date: string) {
  await page.goto(`/search?q=${encodeURIComponent(prodName)}`);
  await page.getByRole("checkbox", { name: search.result.selectRow(prodName) }).first().check();
  await page.getByRole("button", { name: search.result.quote, exact: true }).first().click();
  const dialog = page.getByRole("dialog", { name: q.title });
  await dialog.locator('input[name="items.0.orderUnitPrice"]').fill(price);
  await dialog.locator('input[name="items.0.reqDeliDate"]').fill(date);
  await dialog.getByRole("button", { name: q.submit(1), exact: true }).click();
  await expect(page.getByRole("dialog", { name: q.doneTitle })).toBeVisible();
  await page.keyboard.press("Escape");
}

test("체크리스트 3·4: 견적 조정 3번 → 수락 → 구매 → 거래완료 → 이력, 취소 → 취소됨 탭", async ({ page }) => {
  test.setTimeout(900_000);
  await page.setViewportSize({ width: 1280, height: 860 });
  const stamp = Date.now().toString().slice(-8);
  const seller = `e2eck${stamp}`;
  const buyer = `e2ecb${stamp}`;
  const prodName = `체크 ${stamp}`;
  const d1 = kstDay(10);
  const d2 = kstDay(12);
  const d3 = kstDay(14);
  const confirms: string[] = [];
  page.on("dialog", (d) => {
    confirms.push(d.message());
    void d.accept();
  });
  const row = () => page.getByRole("table").getByRole("row").filter({ hasText: prodName });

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
    await page.locator('input[name="deliveryDate"]').fill(kstDay(7));
    await page.getByRole("button", { name: listing.form.submit, exact: true }).click();
    await expect(page).toHaveURL(/\/listings\/UP\d{9}\/\d{14}$/);
    await logOut(page);
  });

  await test.step("구매자 견적 9000 → 기다리는 쪽이라 [취소]만 (3c)", async () => {
    await signUp(page, buyer, String((Number(stamp) + 1) % 100_000_000).padStart(8, "0"));
    await logIn(page, buyer);
    await quote(page, prodName, "9000", d1);
    await page.goto("/my/activity?tab=purchases");
    await expect(row().getByText(t.stats.quoteRequested)).toBeVisible();
    await expect(page.getByRole("button", { name: t.cancelAria(prodName) })).toBeVisible();
    await expect(page.getByRole("button", { name: t.acceptAria(prodName) })).toHaveCount(0);
    await shot(page, "구매자-견적요청-취소만");
    await logOut(page);
  });

  await test.step("판매자 차례: 아이콘 버튼, [취소] 없음 / 조정 9000·10000 막힘, 9500 됨 (3a 3c)", async () => {
    await logIn(page, seller);
    await page.goto("/my/activity?tab=requests");
    await expect(page.getByRole("button", { name: t.acceptAria(prodName) })).toBeVisible();
    await expect(page.getByRole("button", { name: t.cancelAria(prodName) })).toHaveCount(0);
    // 별명 없는 구매자는 로그인 아이디로 보인다 (#209)
    await expect(row()).toContainText(buyer);
    await shot(page, "판매자-차례-아이콘버튼");
    await page.getByRole("button", { name: t.adjustAria(prodName) }).click();
    const dialog = page.getByRole("dialog", { name: a.title });
    const price = dialog.locator('input[name="orderUnitPrice"]');
    const send = dialog.getByRole("button", { name: a.submit });
    await expect(dialog.getByText(a.rangeHint(9000, 10000))).toBeVisible();
    // 9000 은 지금 제안 그대로라 "바꿔 주세요", 10000 은 범위 밖
    for (const [bad, message] of [["9000", a.validation.unchanged], ["10000", a.validation.range(9000, 10000)]]) {
      await price.fill(bad);
      await price.blur();
      await expect(dialog.getByText(message)).toBeVisible();
      await expect(send).toBeDisabled();
    }
    await shot(page, "판매자-조정-범위오류");
    await price.fill("9500");
    await price.blur();
    await expect(send).toBeEnabled();
    await send.click();
    await expect(dialog).toBeHidden();
    await expect(row()).toContainText("9,500");
    await expect(row().getByText(t.adjustCount(1))).toBeVisible();
    // 이제 기다리는 쪽 — [취소]가 생긴다
    await expect(page.getByRole("button", { name: t.cancelAria(prodName) })).toBeVisible();
    await shot(page, "판매자-조정후-기다림");
    await logOut(page);
  });

  await test.step("구매자 차례: [취소] 없음, 조정창에 바뀐 단가 9,000 → 9,500, 날짜만 바꿔 조정 (3b 3c 3d)", async () => {
    await logIn(page, buyer);
    await page.goto("/my/activity?tab=purchases");
    await expect(page.getByRole("button", { name: t.cancelAria(prodName) })).toHaveCount(0);
    await page.getByRole("button", { name: t.adjustAria(prodName) }).click();
    const dialog = page.getByRole("dialog", { name: a.title });
    await expect(dialog.getByText(a.changed(a.orderUnitPrice, "9,000", "9,500"))).toBeVisible();
    await shot(page, "구매자-조정창-바뀐단가");
    await dialog.locator('input[name="reqDeliDate"]').fill(d2);
    await dialog.getByRole("button", { name: a.submit }).click();
    await expect(dialog).toBeHidden();
    await expect(row().getByText(t.adjustCount(2))).toBeVisible();
    await logOut(page);
  });

  await test.step("판매자 3번째 조정: 단가 구간이 비어 날짜만 (3d)", async () => {
    await logIn(page, seller);
    await page.goto("/my/activity?tab=requests");
    await page.getByRole("button", { name: t.adjustAria(prodName) }).click();
    const dialog = page.getByRole("dialog", { name: a.title });
    await expect(dialog.getByText(a.rangeEmptyHint)).toBeVisible();
    await shot(page, "판매자-3번째-날짜만");
    await dialog.locator('input[name="reqDeliDate"]').fill(d3);
    await dialog.getByRole("button", { name: a.submit }).click();
    await expect(dialog).toBeHidden();
    await expect(row().getByText(t.adjustCount(3))).toBeVisible();
    await logOut(page);
  });

  await test.step("구매자: 3번 다 써서 [조정] 없음, [수락] 확인 문구에 바뀐 날짜 (3e)", async () => {
    await logIn(page, buyer);
    await page.goto("/my/activity?tab=purchases");
    await expect(page.getByRole("button", { name: t.acceptAria(prodName) })).toBeVisible();
    await expect(page.getByRole("button", { name: t.adjustAria(prodName) })).toHaveCount(0);
    await shot(page, "구매자-조정3번-조정버튼없음");
    confirms.length = 0;
    await page.getByRole("button", { name: t.acceptAria(prodName) }).click();
    await expect(row().getByText(t.stats.quoteAccepted)).toBeVisible();
    expect(confirms[0]).toContain(a.changed(a.reqDeliDate, d2, d3));
  });

  await test.step("구매자 [구매] → 구매요청 → [내역] 모달: 단계·누가 했는지·최근 변경·한국 시각 (3f 4a 4b)", async () => {
    await page.getByRole("button", { name: t.buyAria(prodName) }).click();
    const buy = page.getByRole("dialog", { name: trade.purchase.title });
    await buy.getByRole("button", { name: trade.purchase.submit, exact: true }).click();
    await expect(page.getByRole("dialog", { name: trade.purchase.doneTitle })).toBeVisible();
    await page.keyboard.press("Escape");
    await expect(row().getByText(t.stats.requested)).toBeVisible();

    await page.getByRole("button", { name: trade.trail.openAria(prodName) }).click();
    const trail = page.getByRole("dialog", { name: trade.trail.title });
    const tt = trade.trail;
    const expected = [
      `${tt.actors.buyer} ${tt.actions.quoteRequest}`,
      `${tt.actors.seller} ${tt.actions.adjust}`,
      `${tt.actors.buyer} ${tt.actions.adjust}`,
      `${tt.actors.seller} ${tt.actions.adjust}`,
      `${tt.actors.buyer} ${tt.actions.accept}`,
      `${tt.actors.buyer} ${tt.actions.purchaseRequest}`,
    ];
    const lines = trail.locator("ol > li > div > span.font-bold");
    await expect(lines).toHaveText(expected);
    await expect(trail.getByText(tt.lastChange, { exact: false })).toBeVisible();
    const header = await trail.getByText(tt.lastChange, { exact: false }).textContent();
    expect(kstHours().some((h) => header?.includes(h))).toBe(true);
    await shot(page, "구매자-진행내역");
    await page.keyboard.press("Escape");
  });

  await test.step("구매자 [거래완료] → 내 거래이력에 한 줄, 시각이 한국 시각 (3f 4d)", async () => {
    await page.getByRole("button", { name: t.completeAria(prodName) }).click();
    // 그 자리에서 구매확정으로 바뀌고, 다시 열면 진행 중 목록에서 빠진다
    await expect(row().getByText(t.stats.confirmed)).toBeVisible();
    await page.reload();
    await expect(page.getByText(my.purchases.emptyTitle)).toBeVisible();
    await expect(row()).toHaveCount(0);
    await page.goto("/my/history");
    await expect(row()).toHaveCount(1);
    const text = await row().textContent();
    expect(kstHours().some((h) => text?.includes(h))).toBe(true);
    await shot(page, "구매자-거래이력");
    // 기간 필터는 한국 날짜 기준 (#208): 오늘만 고르면 보이고, 어제까지면 안 보인다
    await page.goto(`/my/history?from=${kstDay(0)}&to=${kstDay(0)}`);
    await expect(row()).toHaveCount(1);
    await page.goto(`/my/history?to=${kstDay(-1)}`);
    await page.waitForLoadState("networkidle");
    await expect(page.getByText(prodName)).toHaveCount(0);
  });

  await test.step("구매자 다시 견적 → [취소] → 취소됨 탭에 보이고 [내역] 열림, 거래이력엔 안 늘어남 (4c 4d)", async () => {
    await quote(page, prodName, "9000", d1);
    await page.goto("/my/activity?tab=purchases");
    await page.getByRole("button", { name: t.cancelAria(prodName) }).click();
    await expect(row()).toHaveCount(0);
    await page.goto("/my/activity?tab=canceled");
    // 취소됨 탭은 표가 아니라 줄 목록 — 그 거래의 [내역] 버튼으로 찾는다
    await expect(page.getByRole("button", { name: trade.trail.openAria(prodName) })).toHaveCount(1);
    await page.getByRole("button", { name: trade.trail.openAria(prodName) }).click();
    const trail = page.getByRole("dialog", { name: trade.trail.title });
    await expect(trail.getByText(trade.trail.actions.cancel, { exact: true })).toBeVisible();
    await shot(page, "구매자-취소됨-내역");
    await page.keyboard.press("Escape");
    await page.goto("/my/history");
    await expect(row()).toHaveCount(1);
    await logOut(page);
  });

  await test.step("판매자 취소됨 탭에도 같은 거래 (4c)", async () => {
    await logIn(page, seller);
    await page.goto("/my/activity?tab=canceled");
    // 취소됨 탭은 표가 아니라 줄 목록 — 그 거래의 [내역] 버튼으로 찾는다
    await expect(page.getByRole("button", { name: trade.trail.openAria(prodName) })).toHaveCount(1);
    await shot(page, "판매자-취소됨");
    await expect(page.getByText(buyer).first()).toBeVisible();
  });
});
