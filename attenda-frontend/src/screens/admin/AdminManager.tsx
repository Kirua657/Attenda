"use client";
import { PasswordDialog } from "@/components/common/PasswordOptions";
import CsvImport from "./CsvImport";
import IssuedPasswords, { type IssuedAccount } from "./IssuedPasswords";
import Link from "next/link";
import { useEffect, useRef, useState } from "react";
import { api, errorMessage } from "@/lib/api";
import { allRows } from "@/lib/admin-api";
import { fromLocal, localInput } from "@/lib/date";
import type { AdminResource, AdminField, AdminRow, PageResult, Value } from "@/types/reporting";
import styles from "./AdminManager.module.css";
function textValue(v: Value | undefined) { return v === null || v === undefined ? "" : String(v); }
const labels: Record<string, string> = {
  ENROLLED: "在籍", LEAVE: "休学", WITHDRAWN: "退学", GRADUATED: "卒業",
  NORMAL: "対面", ONLINE: "Web授業", PLANNED: "実施予定", HELD: "実施済み", CANCELLED: "休講",
  SCHOOL: "学校全体", CLASS: "クラス", LESSON: "個別授業", INDIVIDUAL: "個別",
  COUNT: "予定に含める", REMOVE: "予定から除く", REPLACE: "補講で振替", UNDECIDED: "未決定",
};
function choiceLabel(value: string) { return labels[value] ?? value; }
function fieldLabel(field: AdminField) {
  return field.name === "lateConversionCount" ? "遅刻扱いから欠課1時限への換算回数" : field.label;
}

export function RecordForm({ resource, row, options, initialValues, onCancel, onSaved }: {
  resource: AdminResource; row: AdminRow | null; options: Record<string, AdminRow[]>;
  initialValues?: Record<string, Value>; onCancel: () => void; onSaved: (saved: AdminRow) => void;
}) {
  const [originalValues] = useState<Record<string, Value>>(() => Object.fromEntries(resource.fields.filter(f => !row || !f.createOnly).map(f => {
    let v: Value = row?.[f.name] ?? f.defaultValue ?? (f.type === "checkbox" ? false : "");
    if (f.type === "datetime-local" && v) v = localInput(new Date(String(v)), true);
    if (f.name === "studentState" && !v) v = "ENROLLED";
    return [f.name, v];
  })));
  const [values, setValues] = useState(() => ({ ...originalValues, ...initialValues }));
  const [review, setReview] = useState(false), [busy, setBusy] = useState(false), [error, setError] = useState("");
  const dialog = useRef<HTMLDialogElement>(null);
  useEffect(() => { dialog.current?.showModal(); }, []);
  function update(field: string, value: Value) { setValues(v => {
    const next = { ...v, [field]: value };
    if (!row && resource.name === "courses" && field === "subjectId") {
      const subject = options.subjects?.find(s => s.id === String(value));
      const type = options["subject-types"]?.find(t => t.id === String(subject?.subjectTypeId));
      if (type) { next.requiredNumerator = type.requiredNumerator; next.requiredDenominator = type.requiredDenominator; }
    }
    return next;
  }); }
  const fields = resource.fields.filter(f => !row || !f.createOnly);
  const visibleFields = fields.filter(field => field.name !== "earlyConversionCount");
  function display(field: AdminField) { const v = values[field.name]; if (field.type === "password") return "入力済み（非表示）"; if (field.type === "checkbox") return v ? "はい" : "いいえ"; if (field.reference) return options[field.reference]?.find(r => r.id === String(v))?.label ?? "未設定"; return (field.type === "select" ? choiceLabel(textValue(v)) : textValue(v)) || "未設定"; }
  async function save() {
    setBusy(true); setError("");
    const body: Record<string, Value> = {};
    for (const f of fields) {
      const v = values[f.name];
      if (row && v === originalValues[f.name]) continue;
      body[f.name] = f.type === "checkbox" ? Boolean(v) : v === "" || v === undefined || v === null ? null : f.type === "number" ? Number(v) : f.type === "datetime-local" ? fromLocal(String(v)) : v;
    }
    if (row) body.etag = row.etag;
    try { const saved = await api<AdminRow>(`/api/admin/${resource.name}${row ? `/${row.id}` : ""}`, { method: row ? "PATCH" : "POST", body }); setValues({}); onSaved(saved); }
    catch (e) { setError(errorMessage(e)); setReview(false); } finally { setBusy(false); }
  }
  return <dialog ref={dialog} className={styles.form} aria-labelledby="edit-heading" onCancel={e => {
    e.preventDefault();
    if (!busy) onCancel();
  }}><h2 id="edit-heading">{resource.label}の{row ? "変更" : "新規登録"}</h2>
    {resource.name === "subject-types" || resource.name === "courses" ? <p className="notice">卒研版の必要出席率を設定します。授業編成では科目の標準値を引き継ぎ、遅刻扱いの合計から欠課へ換算します。</p> : null}
    {resource.name === "students" && !row && <p className="notice">初期パスワードは自動で作成されます（英字と数字の12文字）。登録後に1回だけ表示されるので、控えて本人に伝えてください。</p>}
    {resource.name === "lessons" && <p className="notice">1件が1時限です。開始前に教室・配置版を準備してください。休講には範囲・理由・予定数の取扱いが必要です。補講の振替元はREPLACEにした休講を選びます。</p>}
    {error && <p className="error" role="alert">{error}</p>}
    {review ? <><p>登録内容を確認してください。</p><dl className={styles.review}>{visibleFields.map(f => <div key={f.name}><dt>{fieldLabel(f)}</dt><dd>{display(f)}</dd></div>)}</dl><div className="actions"><button disabled={busy} onClick={() => void save()}>{busy ? "保存中…" : "この内容で保存"}</button><button className="secondary" disabled={busy} onClick={() => setReview(false)}>入力に戻る</button></div></> : <form onSubmit={e => { e.preventDefault(); setReview(true); }}><div className={styles.fields}>{visibleFields.map(f => <label key={f.name} className={f.type === "checkbox" ? "check" : undefined}>{f.type === "checkbox" ? <><input type="checkbox" checked={Boolean(values[f.name])} onChange={e => update(f.name, e.target.checked)} />{fieldLabel(f)}</> : <>{fieldLabel(f)}{f.required && " *"}
      {f.type === "reference" ? <select required={f.required} value={textValue(values[f.name])} onChange={e => update(f.name, e.target.value)}><option value="">選択してください</option>{options[f.reference ?? ""]?.map(r => <option key={r.id} value={r.id}>{r.label}</option>)}</select>
        : f.type === "select" ? <select required={f.required} value={textValue(values[f.name])} onChange={e => update(f.name, e.target.value)}>{!f.required && <option value="">未設定</option>}{f.choices.map(c => <option key={c} value={c}>{choiceLabel(c)}</option>)}</select>
          : f.type === "textarea" ? <textarea required={f.required} maxLength={f.maxLength} value={textValue(values[f.name])} onChange={e => update(f.name, e.target.value)} rows={3} />
            : <input type={f.type} step={f.type === "datetime-local" ? 1 : undefined} required={f.required} min={f.min ?? undefined} max={f.max ?? undefined} maxLength={f.maxLength || undefined} minLength={f.type === "password" ? 12 : undefined} autoComplete={f.type === "password" ? "new-password" : undefined} value={textValue(values[f.name])} onChange={e => update(f.name, e.target.value)} disabled={Boolean(row && resource.name === "periods" && f.name === "periodNo")} />}</>}</label>)}</div><div className="actions"><button>入力内容を確認</button><button type="button" className="secondary" onClick={onCancel}>キャンセル</button></div></form>}
  </dialog>;
}
function BulkFromClass({ options, onSaved }: { options: Record<string, AdminRow[]>; onSaved: (message: string) => void }) {
  const [error, setError] = useState(""), [busy, setBusy] = useState(false);
  async function submit(e: React.FormEvent<HTMLFormElement>) { e.preventDefault(); const f = new FormData(e.currentTarget); setBusy(true); setError(""); try { const r = await api<{ added: number; skipped: number }>("/api/admin/course-students/from-class", { method: "POST", body: { courseId: f.get("courseId"), classId: f.get("classId"), validFrom: f.get("validFrom"), validUntil: f.get("validUntil") || null, reason: f.get("reason") } }); onSaved(`${r.added}人を追加、既存の${r.skipped}件を保持しました。`); } catch (err) { setError(errorMessage(err)); } finally { setBusy(false); } }
  return <details className="panel"><summary>クラスから授業対象者を一括追加</summary><p>既存の個別指定と期間は上書きしません。開始済み授業に影響する追加はできません。</p><form onSubmit={submit}><div className={styles.fields}><label>開講授業<select name="courseId" required><option value="">選択</option>{options.courses?.map(r => <option key={r.id} value={r.id}>{r.label}</option>)}</select></label><label>クラス<select name="classId" required><option value="">選択</option>{options.classes?.map(r => <option key={r.id} value={r.id}>{r.label}</option>)}</select></label><label>対象開始日<input type="date" name="validFrom" required /></label><label>対象終了日（含まない）<input type="date" name="validUntil" /></label><label>理由<textarea name="reason" required maxLength={2000} /></label></div>{error && <p className="error" role="alert">{error}</p>}<button disabled={busy}>既存の指定を保持して追加</button></form></details>;
}
export default function AdminManager({ resourceName, initialQuery = "" }: { resourceName: string; initialQuery?: string }) {
  const [meta, setMeta] = useState<AdminResource | null>(null), [data, setData] = useState<PageResult<AdminRow> | null>(null), [options, setOptions] = useState<Record<string, AdminRow[]>>({});
  const [classFilter, setClassFilter] = useState(""), [issued, setIssued] = useState<IssuedAccount[]>([]);
  // 学生とクラス所属は、検索のほかにクラスごとに絞り込める
  const byClass = resourceName === "students" || resourceName === "class-memberships";
  const [page, setPage] = useState(1), [query, setQuery] = useState(initialQuery), [revision, setRevision] = useState(0), [editing, setEditing] = useState<AdminRow | null | undefined>(undefined), [error, setError] = useState(""), [notice, setNotice] = useState("");
  useEffect(() => { const c = new AbortController(); api<{ items: AdminResource[] }>("/api/admin/resources", { signal: c.signal }).then(async r => {
    const m = r.items.find(x => x.name === resourceName); if (!m) throw new Error("この管理画面はありません。"); setMeta(m);
    const refs = [...new Set(m.fields.map(f => f.reference).filter((v): v is string => v !== null).concat(resourceName === "course-students" || resourceName === "students" ? ["classes"] : resourceName === "courses" ? ["subject-types"] : []))];
    const entries = await Promise.all(refs.map(async name => [name, await allRows(name, c.signal)] as const)); if (!c.signal.aborted) setOptions(Object.fromEntries(entries));
  }).catch(e => { if (!c.signal.aborted) setError(errorMessage(e)); }); return () => c.abort(); }, [resourceName, revision]);
  useEffect(() => { const c = new AbortController(); api<PageResult<AdminRow>>(`/api/admin/${resourceName}?page=${page}&q=${encodeURIComponent(query)}${byClass && classFilter ? `&classId=${encodeURIComponent(classFilter)}` : ""}`, { signal: c.signal }).then(r => { setData(r); setError(""); }).catch(e => { if (!c.signal.aborted) setError(errorMessage(e)); }); return () => c.abort(); }, [resourceName, byClass, page, query, classFilter, revision]);
  const visible = resourceName === "lessons" ? ["lessonDate", "periodNo", "courseId", "startsAt", "executionStatus"] : resourceName === "courses" ? ["courseCode", "subjectId", "termId", "classId", "teacherId", "isActive"] : null;
  const fields = meta ? visible ? visible.map(n => meta.fields.find(f => f.name === n)).filter((f): f is AdminField => f !== undefined) : meta.fields.filter(f => !f.createOnly && f.name !== "password").slice(0, 5) : [];
  function cell(row: AdminRow, field: AdminField) {
    const value = textValue(row[field.name]);
    if (field.name === "studentState") return choiceLabel(value) || "—";
    if (field.reference) return value ? options[field.reference]?.find(option => option.id === value)?.label ?? value : "—";
    if (field.type === "checkbox") return row[field.name] ? "有効" : "無効";
    if (field.type === "datetime-local" && value) return new Date(value).toLocaleString("ja-JP", { timeZone: "Asia/Tokyo" });
    return (field.type === "select" ? choiceLabel(value) : value) || "—";
  }
  const [resetTarget, setResetTarget] = useState<AdminRow | null>(null);
  function saved(message = "保存しました。", accounts: IssuedAccount[] = []) { setEditing(undefined); setNotice(message); if (accounts.length) setIssued(accounts); setRevision(v => v + 1); }
  function created(row: AdminRow) {
    if (resourceName === "students" && typeof row.initialPassword === "string")
      saved("学生を登録しました。初期パスワードを控えてください。", [{ studentNo: String(row.studentNo), displayName: String(row.displayName), loginId: String(row.loginId), initialPassword: row.initialPassword }]);
    else saved();
  }
  // クラスごとの表示ボタン（新しい年度・名前順）
  const classButtons = (options.classes ?? []).filter(c => c.isActive !== false)
    .sort((a, b) => Number(b.academicYear ?? 0) - Number(a.academicYear ?? 0) || a.label.localeCompare(b.label, "ja"));
  return <>
    <header className="section-heading">
      <h1>{meta?.label ?? "管理データ"}管理</h1>
      <button type="button" disabled={!meta} onClick={() => { setNotice(""); setEditing(null); }}>新規登録</button>
    </header>
    {resourceName === "lessons" && <nav className={styles.menu} aria-label="授業の準備"><Link href="/admin/course-students">授業に学生を追加</Link><Link href="/admin/seats">座席を割り当てる</Link></nav>}
    {resourceName === "classes" && <Link href="/admin/class-memberships">クラス所属・出席番号を見る</Link>}
    {resetTarget && <PasswordDialog target={resetTarget} close={() => setResetTarget(null)} />}
    {["students", "teachers", "lessons"].includes(resourceName) && <CsvImport key={resourceName} resource={resourceName} saved={saved} />}
    {notice && <p className="notice" role="status">{notice}</p>}{error && <p role="alert" className="error">{error}</p>}
    {issued.length > 0 && <IssuedPasswords accounts={issued} close={() => setIssued([])} />}
    <section className="panel">
      {byClass && <div className={styles.classFilter} role="group" aria-label="クラスごとに表示">
        <span>クラス：</span>
        {[{ id: "", label: "すべて" }, ...classButtons.map(c => ({ id: c.id, label: String(c.className ?? c.label) })),
          ...(resourceName === "students" ? [{ id: "none", label: "クラス未所属" }] : [])].map(c =>
          <button key={c.id || "all"} type="button" className="secondary compact" aria-pressed={classFilter === c.id}
            onClick={() => { setClassFilter(c.id); setPage(1); }}>{c.label}</button>)}
      </div>}
      <form className={`toolbar ${styles.listToolbar}`} onSubmit={e => {
        e.preventDefault();
        setQuery(String(new FormData(e.currentTarget).get("q") ?? ""));
        setPage(1);
        setRevision(v => v + 1);
      }}>
        <label>検索<input name="q" maxLength={100} placeholder="コード・名称など" defaultValue={initialQuery} /></label>
        <button className="secondary">検索</button>
      </form>
      {data && meta ? <>
        <p className="muted">{byClass && classFilter ? `${classFilter === "none" ? "クラス未所属" : classButtons.find(c => c.id === classFilter)?.className ?? ""}：` : ""}{data.total}件 / {page}ページ</p>
        <div className="table-scroll"><table className={styles.table}>
          <thead><tr>{fields.map(field => <th key={field.name}>{field.label}</th>)}{resourceName === "students" && <><th>クラス</th><th>出席番号</th></>}<th>操作</th></tr></thead>
          <tbody>{data.items.map(row => <tr key={row.id}>
            {fields.map(field => <td key={field.name}>{cell(row, field)}</td>)}
            {resourceName === "students" && <><td>{textValue(row.currentClassName) || "—"}</td><td>{textValue(row.currentAttendanceNo) || "—"}</td></>}
            <td><div className={styles.rowActions}>
              <button className="secondary compact" disabled={resourceName === "lessons" && row.attendanceState !== "NOT_STARTED"}
                onClick={() => { setNotice(""); setEditing(row); }}>変更</button>
              {(resourceName === "students" || resourceName === "teachers") && row.isActive &&
                <button className="secondary compact" onClick={() => setResetTarget(row)}>パスワード再設定</button>}
              {resourceName === "students" && <Link href={`/admin/class-memberships?q=${encodeURIComponent(String(row.studentNo))}`}>所属・出席番号</Link>}
              {resourceName === "lessons" && <Link href={`/teacher/lessons/${row.id}`}>名簿</Link>}
            </div></td>
          </tr>)}</tbody>
        </table></div>
        {data.items.length === 0 && <p>登録されたデータはありません。</p>}
        {data.total > data.pageSize && <div className={`actions ${styles.pagination}`}>
          <button className="secondary" disabled={page === 1} onClick={() => setPage(v => v - 1)}>前へ</button>
          <button className="secondary" disabled={page * data.pageSize >= data.total} onClick={() => setPage(v => v + 1)}>次へ</button>
        </div>}
      </> : !error && <p aria-busy="true">管理データを取得しています…</p>}
    </section>{resourceName === "course-students" && <BulkFromClass options={options} onSaved={saved} />}
    {meta && editing !== undefined && <RecordForm key={`${resourceName}-${editing?.id ?? "new"}`} resource={meta}
      row={editing} options={options} onCancel={() => setEditing(undefined)} onSaved={row => editing ? saved() : created(row)} />}
  </>;
}
