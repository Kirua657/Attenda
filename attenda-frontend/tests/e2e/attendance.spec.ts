import { test, expect } from "@playwright/test";
import type { Page } from "@playwright/test";
import QRCode from "qrcode";
import path from "node:path";
const password = process.env.ATTENDA_DEV_PASSWORD;
test.beforeAll(() => { if (!password) throw new Error("ATTENDA_DEV_PASSWORDへ検証用パスワードを設定してください。"); });
async function login(page: Page, id: string) {
  await page.goto("/login"); await page.getByLabel("ログインID", { exact: true }).fill(id);
  await page.getByLabel("パスワード", { exact: true }).fill(password!);
  await page.getByRole("button", { name: "ログイン", exact: true }).click();
  await expect(page).toHaveURL(id.startsWith("teacher") ? /\/teacher$/ : /\/student$/);
}
test("教員のQR発行から学生のカメラ登録、確定、理由付き訂正まで", async ({ browser, baseURL, request }) => {
  // 毎回専用の授業を作り、ほかの授業や直前の実行結果に依存しない。
  const csrf = async () => {
    const token = await (await request.get("/api/auth/csrf")).json();
    return { [token.headerName]: token.token };
  };
  const loginResult = await request.post("/api/auth/login", {
    headers: await csrf(), form: { loginId: "admin-demo", password: password! },
  });
  expect(loginResult.status()).toBe(200);
  const instant = Date.now();
  const jst = new Date(instant + 9 * 3600000).toISOString();
  const day = jst.slice(0, 10);
  const fixture = await request.post("/api/admin/lessons/import", {
    headers: await csrf(), data: [["DEV-C1", "DEV-T1", day, "1", jst.slice(11, 23), "23:59:59", "NORMAL"]],
  });
  expect(fixture.status()).toBe(200);
  const teacherContext = await browser.newContext({ baseURL, viewport: { width: 1440, height: 1000 } });
  const studentContext = await browser.newContext({ baseURL, viewport: { width: 390, height: 844 } });
  try {
    const teacher = await teacherContext.newPage(); await login(teacher, "teacher-demo");
    const response = await teacher.request.get(`/api/teacher/lessons?date=${day}`);
    const lessons = (await response.json()).items as { lessonId: string; startsAt: string }[];
    const lesson = lessons.find(item => Date.parse(item.startsAt) === instant);
    expect(lesson).toBeDefined();
    await teacher.locator(`a[href="/teacher/lessons/${lesson!.lessonId}"]`).click();
    await teacher.getByRole("button", { name: "基準を確定して受付開始" }).click();
    await expect(teacher.getByRole("img", { name: "学生の出席登録用QRコード" })).toBeVisible();
    const token = await teacher.getByTestId("qr-token").textContent();
    const image = await QRCode.toDataURL(token!, { width: 300, margin: 4 });
    await studentContext.addInitScript(({ image }) => {
      Object.defineProperty(navigator.mediaDevices, "getUserMedia", { value: async () => {
        const img = new Image(); img.src = image;
        await new Promise<void>((resolve, reject) => { img.onload = () => resolve(); img.onerror = reject; });
        const canvas = document.createElement("canvas"); canvas.width = 640; canvas.height = 480;
        const ctx = canvas.getContext("2d")!; ctx.fillStyle = "white"; ctx.fillRect(0, 0, 640, 480); ctx.drawImage(img, 170, 90);
        const stream = canvas.captureStream(10);
        (window as unknown as { testTracks: MediaStreamTrack[] }).testTracks = stream.getTracks();
        requestAnimationFrame(() => ctx.drawImage(img, 170, 90));
        return stream;
      } });
    }, { image });
    const student = await studentContext.newPage(); await login(student, "student-a");
    await expect(student.getByRole("heading", { name: "今日の授業", exact: true })).toBeVisible();
    await expect(student.getByRole("navigation", { name: "学生メニュー" })).toBeInViewport();
    if (process.env.ATTENDA_SCREENSHOTS) {
      await student.screenshot({ path: path.join(process.env.ATTENDA_SCREENSHOTS, "student-home-mobile.png") });
    }
    await student.getByRole("link", { name: "QRを読み取る", exact: true }).click();
    if (process.env.ATTENDA_SCREENSHOTS) {
      await student.screenshot({ path: path.join(process.env.ATTENDA_SCREENSHOTS, "student-scan-mobile.png") });
    }
    await student.getByRole("button", { name: "カメラを開始" }).click();
    await expect(student.getByRole("heading", { name: "出席情報を登録しました" })).toBeVisible();
    expect(await student.evaluate(() => (window as unknown as { testTracks: MediaStreamTrack[] }).testTracks.every(t => t.readyState === "ended"))).toBe(true);
    await expect(teacher.getByRole("row").filter({ hasText: "検証用 学生A" })).toContainText("出席", { timeout: 10_000 });
    teacher.once("dialog", dialog => dialog.accept());
    await teacher.getByRole("button", { name: "受付を終了", exact: true }).click();
    await expect(teacher.getByRole("row").filter({ hasText: "検証用 学生B" })).toContainText("未登録・未確認");
    await teacher.getByRole("button", { name: "出席確定へ進む" }).click();
    await teacher.getByRole("button", { name: "未登録者を欠課として確定する" }).click();
    await expect(teacher.getByRole("row").filter({ hasText: "検証用 学生B" })).toContainText("欠課");
    await teacher.getByRole("row").filter({ hasText: "検証用 学生B" }).getByRole("button", { name: "訂正" }).click();
    await teacher.getByLabel("基本区分").selectOption("APPROVED_ABSENCE");
    await teacher.getByLabel("訂正理由").fill("架空データの結合テストで公認欠席を確認");
    await teacher.getByRole("button", { name: "理由を記録して保存" }).click();
    await expect(teacher.getByRole("dialog")).not.toBeVisible();
    await expect(teacher.getByRole("row").filter({ hasText: "検証用 学生B" })).toContainText("公認欠席");
    if (process.env.ATTENDA_SCREENSHOTS) {
      await teacher.screenshot({ path: path.join(process.env.ATTENDA_SCREENSHOTS, "teacher-desktop.png"), fullPage: true });
      await student.screenshot({ path: path.join(process.env.ATTENDA_SCREENSHOTS, "student-mobile.png"), fullPage: true });
    }
    expect(await student.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
    await student.getByRole("link", { name: "ホーム", exact: true }).click();
    await student.getByRole("button", { name: "ログアウト" }).click();
    await expect(student).toHaveURL(/\/login$/);
  } finally { await teacherContext.close(); await studentContext.close(); }
});
test("カメラ拒否を案内し、画面を離れた後のカメラ開始も停止する", async ({ page }) => {
  await login(page, "student-b");
  await page.goto("/student/scan");
  await page.evaluate(() => Object.defineProperty(navigator.mediaDevices, "getUserMedia", { configurable: true, value: async () => { throw new DOMException("denied", "NotAllowedError"); } }));
  await page.getByRole("button", { name: "カメラを開始" }).click();
  await expect(page.locator("p[role=alert]")).toContainText("カメラが許可されていません");
  await page.evaluate(() => Object.defineProperty(navigator.mediaDevices, "getUserMedia", { configurable: true, value: async () => {
    const canvas = document.createElement("canvas"); canvas.width = 100; canvas.height = 100;
    const stream = canvas.captureStream(1);
    (window as unknown as { testTracks: MediaStreamTrack[] }).testTracks = stream.getTracks();
    await new Promise(resolve => setTimeout(resolve, 800)); return stream;
  } }));
  await page.getByRole("button", { name: "カメラを開始" }).click();
  await page.getByRole("link", { name: "ホーム", exact: true }).click();
  await expect.poll(() => page.evaluate(() => (window as unknown as { testTracks: MediaStreamTrack[] }).testTracks?.every(t => t.readyState === "ended"))).toBe(true);
});
