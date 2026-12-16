import { test, expect } from "@playwright/test";
import type { APIRequestContext, Page } from "@playwright/test";
import type { AdminRow, AdminResource, PageResult, SeatView } from "../../src/types/reporting";
const password = process.env.ATTENDA_DEV_PASSWORD;
test.beforeAll(() => { if (!password) throw new Error("ATTENDA_DEV_PASSWORDを設定してください。"); });
async function login(page: Page, id: string, initial = password!) { await page.goto("/login"); await page.getByLabel("ログインID", { exact: true }).fill(id); await page.getByLabel("パスワード", { exact: true }).fill(initial); await page.getByRole("button", { name: "ログイン", exact: true }).click(); await expect(page).not.toHaveURL(/\/login$/);
  if (id.startsWith("qa-")) {
    const next = `Change-${id}-2026`;
    await page.getByLabel("仮パスワード", { exact: true }).fill(initial);
    await page.getByLabel("新しいパスワード", { exact: true }).fill(next);
    await page.getByLabel("もう一度入力").fill(next);
    await page.getByRole("button", { name: "変更して再ログイン" }).click();
    await expect(page.getByRole("status")).toContainText("パスワードを変更しました");
    await page.getByLabel("ログインID", { exact: true }).fill(id);
    await page.getByLabel("パスワード", { exact: true }).fill(next);
    await page.getByRole("button", { name: "ログイン", exact: true }).click();
    await expect(page).not.toHaveURL(/\/login/);
  }
}
async function call<T = AdminRow>(request: APIRequestContext, method: string, url: string, data?: unknown): Promise<T> {
  const token = await (await request.get("/api/auth/csrf")).json() as { token: string; headerName: string };
  const result = await request.fetch(url, { method, data, headers: method === "GET" ? {} : { [token.headerName]: token.token } });
  expect(result.ok(), `${method} ${url}: ${await result.text()}`).toBe(true); return await result.json() as T;
}
async function create(request: APIRequestContext, resource: string, body: unknown) { return call(request, "POST", `/api/admin/${resource}`, body); }
async function fixture(request: APIRequestContext) {
  const date = new Intl.DateTimeFormat("sv-SE", { timeZone: "Asia/Tokyo" }).format(new Date());
  const year = Number(date.slice(0, 4));
  const tag = `${Date.now().toString(36)}${Math.floor(Math.random() * 1000)}`;
  const types = await call<PageResult<AdminRow>>(request, "GET", "/api/admin/subject-types");
  const teacher = await create(request, "teachers", { teacherCode: `T${tag}`, displayName: `結合教員${tag}`, loginId: `qa-t-${tag}`, password, isActive: true });
  const clazz = await create(request, "classes", { academicYear: year, className: `結合${tag}`, grade: 1, isActive: true });
  const term = await create(request, "academic-terms", { academicYear: year, termName: `期${tag}`, startsOn: year + "-01-01", endsOn: (year + 1) + "-01-01" });
  const subject = await create(request, "subjects", { subjectCode: `S${tag}`, subjectName: `結合検証科目${tag}`, subjectTypeId: types.items[0].id, isActive: true });
  const course = await create(request, "courses", { courseCode: `C${tag}`, subjectId: subject.id, termId: term.id, classId: clazz.id, teacherId: teacher.id, plannedTotalPeriods: 0, requiredNumerator: 2, requiredDenominator: 3, lateConversionCount: 3, earlyConversionCount: 3, isActive: true });
  const readyCourse = await call(request, "PATCH", `/api/admin/courses/${course.id}`, { etag: course.etag, plannedTotalPeriods: 2 });
  const studentA = await create(request, "students", { studentNo: `A${tag}`, displayName: `結合学生A${tag}`, loginId: `qa-a-${tag}`, studentState: "ENROLLED", isActive: true });
  const studentB = await create(request, "students", { studentNo: `B${tag}`, displayName: `結合学生B${tag}`, loginId: `qa-b-${tag}`, studentState: "ENROLLED", isActive: true });
  for (const [index, student] of [studentA, studentB].entries()) await create(request, "class-memberships", { studentId: student.id, classId: clazz.id, attendanceNo: index + 1, validFrom: year + "-01-01", validUntil: null });
  await create(request, "course-students", { courseId: course.id, studentId: studentB.id, validFrom: year + "-01-01", validUntil: null, assignmentSource: "INDIVIDUAL", reason: "個別指定を保持" });
  const bulk = await call<{ added: number; skipped: number }>(request, "POST", "/api/admin/course-students/from-class", { courseId: course.id, classId: clazz.id, validFrom: year + "-01-01", validUntil: null, reason: "クラスから追加" }); expect(bulk.added).toBe(1); expect(bulk.skipped).toBe(1);
  const room = await create(request, "classrooms", { classroomName: `結合教室${tag}`, isActive: true });
  await call(request, "POST", `/api/admin/classrooms/${room.id}/layouts`, { rows: 1, columns: 2 });
  const timetable = await create(request, "timetables", { courseId: course.id, classroomId: room.id, dayOfWeek: 3, periodNo: "1", isActive: true });
  const makeLesson = (day: string, start: string, end: string) => ({ courseId: course.id, timetableId: timetable.id, teacherId: teacher.id, classroomId: room.id, seatLayoutVersion: 1, periodNo: "1", lessonDate: day, startsAt: start, endsAt: end, deliveryMode: "NORMAL", executionStatus: "PLANNED", isMakeup: false, makeupForLessonId: null, cancellationScope: null, cancellationNote: null, planTreatment: "COUNT" });
  const lesson = await create(request, "lessons", {
    ...makeLesson(date, new Date(Math.max(Date.now() - 60_000, Date.parse(date + "T00:00:00+09:00"))).toISOString(), date + "T23:59:59+09:00"),
    classroomId: null, seatLayoutVersion: null,
  });
  const tomorrow = new Intl.DateTimeFormat("sv-SE", { timeZone: "Asia/Tokyo" }).format(new Date(Date.now() + 86400_000));
  await create(request, "lessons", makeLesson(tomorrow, `${tomorrow}T09:00:00+09:00`, `${tomorrow}T09:50:00+09:00`));
  return { tag, teacher, clazz, term, subject, course: readyCourse, studentA, studentB, room, lesson };
}
test("管理画面で科目を確認して登録・変更し、全管理画面を表示できる", async ({ page }) => {
  await login(page, "admin-demo");const errors: string[] = [];page.on("pageerror", e => errors.push(e.message));
  await page.getByRole("link", { name: "管理ホーム", exact: true }).click();
  await page.getByRole("link", { name: "科目", exact: true }).click();
  await page.getByRole("button", { name: "新規登録", exact: true }).click();const code = `UI${Date.now()}`;
  await page.getByLabel("科目コード", { exact: false }).fill(code);await page.getByLabel("科目名", { exact: false }).fill("画面からの科目追加");
  const type = page.getByLabel("科目区分", { exact: false });await expect(type.locator("option")).not.toHaveCount(1);await type.selectOption({ index: 1 });
  await page.getByRole("button", { name: "入力内容を確認", exact: true }).click();await expect(page.getByText("画面からの科目追加", { exact: true })).toBeVisible();await page.getByRole("button", { name: "この内容で保存", exact: true }).click();await expect(page.getByRole("status")).toContainText("保存しました");
  const row = page.getByRole("row").filter({ hasText: code });await expect(row).toBeVisible();await row.getByRole("button", { name: "変更", exact: true }).click();await page.getByLabel("科目名", { exact: false }).fill("変更後の科目名");await page.getByRole("button", { name: "入力内容を確認" }).click();await page.getByRole("button", { name: "この内容で保存" }).click();await expect(page.getByRole("row").filter({ hasText: code })).toContainText("変更後の科目名");
  const resources = await call<{ items: AdminResource[] }>(page.request, "GET", "/api/admin/resources");
  for (const resource of resources.items) { await page.goto(`/admin/${resource.name}`);await expect(page.getByRole("heading", { name: `${resource.label}管理`, exact: true })).toBeVisible();await expect(page.locator("table")).toBeVisible();await expect(page.locator("p[role=alert]")).toHaveCount(0); }
  expect(errors).toEqual([]);
});
test("管理から授業と座席を準備し、学生の履歴・集計と教員の訂正・履歴を接続する", async ({ browser, baseURL }) => {
  const adminContext = await browser.newContext({ baseURL });const teacherContext = await browser.newContext({ baseURL });const studentContext = await browser.newContext({ baseURL, viewport: { width: 360, height: 800 } });
  try {
    const admin = await adminContext.newPage();await login(admin, "admin-demo");const f = await fixture(admin.request);
    await admin.goto("/admin/lessons");
    const lessonRow = admin.getByRole("row").filter({hasText:String(f.course.courseCode)}).filter({hasText:String(f.lesson.lessonDate)});
    await lessonRow.getByRole("button", {name:"変更",exact:true}).click();await admin.getByLabel("形態", {exact:false}).selectOption("ONLINE");await admin.getByRole("button",{name:"入力内容を確認"}).click();await admin.getByRole("button",{name:"この内容で保存"}).click();await expect(admin.getByRole("status")).toContainText("保存しました");
    const savedLesson=await call(admin.request,"GET",`/api/admin/lessons/${f.lesson.id}`);expect(savedLesson.startsAt).toBe(f.lesson.startsAt);expect(savedLesson.endsAt).toBe(f.lesson.endsAt);
    await admin.goto("/admin/seats");await admin.getByLabel("授業日",{exact:true}).fill(String(f.lesson.lessonDate));
    await admin.getByLabel("授業を検索").fill(String(f.course.courseCode));
    await admin.locator(`[data-lesson="${f.lesson.id}"]`).click();
    await admin.getByRole("group", { name: "当日の教室" }).getByRole("button", { name: String(f.room.classroomName), exact: true }).click();
    await admin.getByRole("combobox", { name: "使う座席配置", exact: true }).selectOption({ label: "1行×2列・2席（配置1）・標準" });
    await admin.getByRole("button", { name: "教室と配置を保存" }).click();
    await expect(admin.getByRole("status")).toContainText("教室と座席配置を保存しました");
    const seats = await call<SeatView>(admin.request, "GET", `/api/admin/lessons/${f.lesson.id}/seats`);
    await admin.getByRole("button",{name:new RegExp(String(f.studentA.displayName))}).dragTo(admin.locator(`[data-seat="${seats.seats[0].seatCode}"]`));
    await admin.getByRole("button",{name:new RegExp(String(f.studentB.displayName))}).click();
    await admin.locator(`[data-seat="${seats.seats[1].seatCode}"]`).click();
    await admin.getByRole("button", { name: "当日の座席割当を保存" }).click();await expect(admin.getByRole("status")).toContainText("座席割当を保存しました");
    const teacher = await teacherContext.newPage();await login(teacher, `qa-t-${f.tag}`);await teacher.goto(`/teacher/lessons/${f.lesson.id}`);
    await teacher.getByRole("button", { name: "基準を確定して受付開始" }).click();
    await expect(teacher.getByRole("img", { name: "学生の出席登録用QRコード" })).toBeVisible();
    const criteria = teacher.locator("details").filter({ hasText: "開始時に確定した基準（参照のみ）" });
    await expect(criteria).not.toHaveAttribute("open");
    await criteria.locator("summary").click();
    await expect(criteria).toHaveAttribute("open", "");
    const token = await teacher.getByTestId("qr-token").textContent();
    const student = await studentContext.newPage();await login(student, `qa-a-${f.tag}`, String(f.studentA.initialPassword));await student.goto("/student/scan");await student.getByText("検証用：QR文字列を入力する", { exact: true }).click();await student.getByLabel("QR文字列", { exact: true }).fill(token!);await student.getByRole("button", { name: "出席を登録", exact: true }).click();await expect(student.getByRole("heading", { name: "出席情報を登録しました" })).toBeVisible();await expect(student.getByText(String(f.subject.subjectName), { exact: true })).toBeVisible();
    await teacher.getByRole("button", { name: "座席表", exact: true }).click();await expect(teacher.getByText(String(f.studentA.displayName), { exact: false })).toBeVisible();await teacher.getByRole("button", { name: "出席番号順一覧", exact: true }).click();
    await teacher.getByLabel("氏名・学籍番号で絞込み").fill(String(f.studentA.studentNo));
    await expect(teacher.getByText("一覧の表示 1人 / 全体 2人")).toBeVisible();
    await teacher.getByRole("button", { name: "受付を終了", exact: true }).click();
    await teacher.getByRole("dialog").getByRole("button", { name: "受付を終了する" }).click();
    const studentARow = teacher.getByRole("row").filter({ hasText: String(f.studentA.studentNo) });
    const studentBRow = teacher.getByRole("row").filter({ hasText: String(f.studentB.studentNo) });
    const pending = teacher.getByRole("button", { name: "未登録・未確認の1人を表示", exact: true });
    await pending.click();
    await expect(studentARow).toHaveCount(0);
    await expect(studentBRow).toBeVisible();
    await teacher.getByRole("button", { name: "全員を表示", exact: true }).click();
    await expect(studentARow).toBeVisible();
    await pending.click();
    await teacher.getByRole("button", { name: "出席確定へ進む" }).click();
    await expect(teacher.getByText("未登録・未確認の1人を欠課として確定します。")).toBeVisible();
    await teacher.getByRole("button", { name: "未登録者を欠課として確定する" }).click();
    await expect(studentARow).toBeVisible();
    const row = teacher.getByRole("row").filter({ hasText: String(f.studentB.studentNo) });await expect(row).toContainText("欠課");await row.getByRole("button", { name: "訂正", exact: true }).click();await teacher.getByLabel("基本区分").selectOption("APPROVED_ABSENCE");await teacher.getByLabel("備考（学生にも表示）", { exact: true }).fill("本人の申請を確認した備考");await teacher.getByLabel("訂正理由").fill("公認欠席の申請を確認");await teacher.getByRole("button", { name: "理由を記録して保存" }).click();await expect(row).toContainText("公認欠席");await row.getByRole("button", { name: "変更履歴", exact: true }).click();await expect(teacher.getByRole("dialog")).toContainText("公認欠席の申請を確認");await teacher.getByRole("button", { name: "閉じる", exact: true }).click();
    await student.getByRole("link", { name: "出席状況", exact: true }).click();
    await expect(student.getByRole("heading", { name: "出席状況", exact: true })).toBeVisible();
    await student.getByRole("article").filter({ hasText: String(f.subject.subjectName) }).getByRole("link", { name: "出席状況と履歴を見る" }).click();
    await expect(student.getByText("100.0%", { exact: true })).toBeVisible();
    const forecast = student.getByRole("region", { name: "追加欠課の見込み" });
    await expect(forecast).toContainText("0時限");
    await expect(forecast).toContainText("設定された出席基準での見込み");
    await student.getByRole("button", { name: "履歴", exact: true }).click();await expect(student.getByRole("article").first()).toContainText(String(f.subject.subjectName));await expect(student.getByText(String(f.studentB.displayName), { exact: true })).toHaveCount(0);expect(await student.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
    await teacher.goto("/teacher/history");await teacher.getByRole("button",{name:"科目別集計",exact:true}).click();await teacher.getByRole("combobox", { name: "担当科目", exact: true }).selectOption(f.course.id);await teacher.getByRole("combobox", { name: "集計する学生", exact: true }).selectOption(f.studentA.id);await expect(teacher.getByText("100.0%", { exact: true })).toBeVisible();
    const later = await call(admin.request, "POST", `/api/admin/classrooms/${f.room.id}/layouts`, { rows: 2, columns: 2 });expect(later.layoutVersion).toBe(2);const frozen = await call<SeatView>(admin.request, "GET", `/api/admin/lessons/${f.lesson.id}/seats`);expect(frozen.seats).toHaveLength(2);expect(frozen.lesson.seatLayoutVersion).toBe(1);
    if (process.env.ATTENDA_SCREENSHOTS) { await teacher.screenshot({ path: `${process.env.ATTENDA_SCREENSHOTS}/report-teacher.png`, fullPage: true });await student.screenshot({ path: `${process.env.ATTENDA_SCREENSHOTS}/report-student-360.png`, fullPage: true });await admin.goto("/admin/subjects");await expect(admin.getByRole("heading", {name:"科目管理",exact:true})).toBeVisible();await expect(admin.locator("table")).toBeVisible();await admin.screenshot({ path: `${process.env.ATTENDA_SCREENSHOTS}/admin-subjects.png`, fullPage: true }); }
  } finally { await Promise.allSettled([adminContext.close(),teacherContext.close(),studentContext.close()]); }
});
