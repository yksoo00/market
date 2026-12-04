import { expect, test, type Page } from "@playwright/test";
import { auth } from "@/messages/auth";
import { my } from "@/messages/my";
import { signup } from "@/messages/signup";

// 개인정보 수정 (설계 2026-12-04): 가입 → 로그인 → 마이페이지 카드 → 비밀번호 재확인(틀린 비밀번호 먼저) → 이메일·주소 수정 → 저장
// → 새로고침해도(재확인 10분 안) 바뀐 값이 폼에 있다
const password = "Test1234!@";
const t = my.profile;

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

test("개인정보 수정: 비밀번호 재확인 후 이메일·주소를 바꾼다", async ({ page }) => {
  const stamp = Date.now().toString().slice(-8);
  const loginId = `prof${stamp}`;
  await signUp(page, loginId, stamp);

  await page.goto("/login");
  await page.locator('input[name="loginId"]').fill(loginId);
  await page.locator('input[name="password"]').fill(password);
  await page.getByRole("button", { name: auth.login.submit, exact: true }).click();
  await expect(page.getByRole("button", { name: my.menu.label })).toBeVisible();

  await page.goto("/my");
  await page.getByRole("link", { name: new RegExp(my.menu.myProfile) }).click();
  await expect(page).toHaveURL(/\/my\/profile$/);

  // 틀린 비밀번호 → 칸 옆 오류, 맞는 비밀번호 → 폼
  await expect(page.getByText(t.reauth.desc)).toBeVisible();
  await page.locator('input[name="password"]').fill("Wrong1234!@");
  await page.getByRole("button", { name: t.reauth.submit }).click();
  await expect(page.locator("#password-error")).toBeVisible();
  await page.locator('input[name="password"]').fill(password);
  await page.getByRole("button", { name: t.reauth.submit }).click();

  await expect(page.getByText("홍길동")).toBeVisible();
  await expect(page.getByText(`010-****-${stamp.slice(4)}`)).toBeVisible();
  const save = page.getByRole("button", { name: t.save });
  await expect(save).toBeDisabled(); // 바뀐 값이 없으면 저장할 수 없다

  await page.locator('input[name="email"]').fill(`new${stamp}@example.com`);
  await page.locator('input[name="address"]').fill("부산시 해운대구");
  await save.click();
  await expect(page.getByRole("status").filter({ hasText: t.saved })).toBeVisible();

  await page.reload();
  await expect(page.locator('input[name="email"]')).toHaveValue(`new${stamp}@example.com`);
  await expect(page.locator('input[name="address"]')).toHaveValue("부산시 해운대구");
});
