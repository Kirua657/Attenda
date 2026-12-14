import { test, expect } from "@playwright/test";

test("CSVプレビュー・一括登録・管理者再発行・スマホ幅で初回変更", async ({ page, browser, baseURL }) => {
  const id = "csv-" + Date.now().toString(36);
  const initial = "Fixture-Only-" + id;
  await page.goto("/login");
  await page.getByLabel("ログインID", { exact: true }).fill("admin-demo");
  await page.getByLabel("パスワード", { exact: true }).fill(process.env.ATTENDA_DEV_PASSWORD!);
  await page.getByRole("button", { name: "ログイン", exact: true }).click();
  await expect(page).toHaveURL(/\/admin$/);
  await page.goto("/admin/students");
  await page.getByText("CSVで一括登録", { exact: true }).click();
  const file = page.getByLabel("CSVファイル");
  const header = "\uFEFF学籍番号,氏名,ログインID,在籍状態\r\n";
  await file.setInputFiles({ name: "error.csv", mimeType: "text/csv", buffer: Buffer.from(header + "invalid,row") });
  await expect(page.locator("details p[role=alert]")).toContainText("列数");
  await file.setInputFiles({ name: "students.csv", mimeType: "text/csv",
    buffer: Buffer.from(header + `${id},"山田,テスト",${id},ENROLLED\r\n`) });
  await expect(page.getByText("山田,テスト", { exact: true }).first()).toBeVisible();
  await page.getByRole("button", { name: "1件を登録する" }).click();
  await expect(page.getByRole("status")).toContainText("一括登録しました");
  // 自動で作った初期パスワード（英字と数字の12文字）が1回だけ表示される
  const issued = page.getByRole("region", { name: /初期パスワードを発行しました/ });
  await expect(issued.getByRole("row").filter({ hasText: id }).locator("output")).toHaveText(/^[A-HJ-NP-Za-km-z2-9]{12}$/);
  page.once("dialog", d => void d.accept());
  await issued.getByRole("button", { name: "控えたので閉じる" }).click();
  await expect(issued).toHaveCount(0);
  await page.getByPlaceholder("コード・名称など").fill(id);
  await page.getByRole("button", { name: "検索", exact: true }).click();
  const row = page.getByRole("row").filter({ hasText: id });
  await row.getByRole("button", { name: "パスワード再設定" }).click();
  const dialog = page.getByRole("dialog");
  await dialog.getByLabel("管理者本人のパスワード").fill(process.env.ATTENDA_DEV_PASSWORD!);
  await dialog.getByRole("checkbox").check();
  await dialog.getByRole("button", { name: "仮パスワードを発行" }).click();
  const temp = await dialog.locator("output").innerText();
  await dialog.getByRole("button", { name: "控えて閉じる" }).click();
  const student = await browser.newPage({ baseURL, viewport: { width: 360, height: 800 } });
  try {
    await student.goto("/login");
    await student.getByLabel("ログインID", { exact: true }).fill(id);
    await student.getByLabel("パスワード", { exact: true }).fill(temp);
    await student.getByRole("button", { name: "ログイン", exact: true }).click();
    await student.getByLabel("仮パスワード", { exact: true }).fill(temp);
    await student.getByLabel("新しいパスワード", { exact: true }).fill(initial);
    await student.getByLabel("もう一度入力").fill(initial);
    expect(await student.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
    await student.getByRole("button", { name: "変更して再ログイン" }).click();
    await expect(student.getByRole("status")).toContainText("パスワードを変更しました");
  } finally { await student.close(); }
});
