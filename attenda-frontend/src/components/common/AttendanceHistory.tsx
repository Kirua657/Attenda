"use client";
import Link from "next/link";
import { useEffect, useState } from "react";
import { api, errorMessage } from "@/lib/api";
import { localInput, time, today } from "@/lib/date";
import type { Course, HistoryItem, PageResult } from "@/types/reporting";
import { AttendanceBadge } from "./StatusBadge";
import RequestCorrection from "@/components/student/RequestCorrection";
import RegisterDownload from "@/components/teacher/RegisterDownload";
import AuditDialog from "@/components/teacher/AuditDialog";
import styles from "./AttendanceHistory.module.css";
function registration(row: HistoryItem) {
  if (!row.registeredAt) return "—";
  const stamp = localInput(new Date(row.registeredAt), true);
  return stamp.startsWith(row.lessonDate) ? time(row.registeredAt) : stamp.replace("T", " ");
}

export default function AttendanceHistory({ teacher = false, courseId, fixedQuery }: { fixedQuery?: string; teacher?: boolean; courseId?: string }) {
  const [courses, setCourses] = useState<Course[]>([]), [data, setData] = useState<PageResult<HistoryItem> | null>(null);
  const [error, setError] = useState(""), [query, setQuery] = useState(fixedQuery ?? (courseId ? `courseId=${courseId}` : "")), [page, setPage] = useState(1), [revision, setRevision] = useState(0), [audit, setAudit] = useState<string | null>(null);
  const role = teacher ? "teacher" : "student";
  useEffect(() => { if (fixedQuery) return; const c = new AbortController(); api<{ items: Course[] }>(`/api/${role}/courses`, { signal: c.signal }).then(r => setCourses(r.items)).catch(e => { if (!c.signal.aborted) setError(errorMessage(e)); }); return () => c.abort(); }, [role,fixedQuery]);
  useEffect(() => { const c = new AbortController(); api<PageResult<HistoryItem>>(`/api/${role}/attendances?${query}&page=${page}`, { signal: c.signal }).then(r => { setData(r); setError(""); }).catch(e => { if (!c.signal.aborted) setError(errorMessage(e)); }); return () => c.abort(); }, [role, query, page, revision]);
  function search(e: React.FormEvent<HTMLFormElement>) { e.preventDefault(); const form = new FormData(e.currentTarget), params = new URLSearchParams(); for (const field of ["courseId", "from", "until"]) { const v = String(form.get(field) ?? ""); if (v) params.set(field, v); } if (courseId) params.set("courseId", courseId); setData(null); setError(""); setQuery(params.toString()); setPage(1); setRevision(x => x + 1); }
  return <section className={teacher ? "panel" : styles.studentHistory}><h2>授業日別の出席履歴</h2>{!fixedQuery && <form className={teacher ? "toolbar" : styles.filters} onSubmit={search}>
    {!courseId && <label>科目<select name="courseId"><option value="">すべて</option>{courses.map(c => <option key={c.courseId} value={c.courseId}>{c.subjectName} / {c.termName} / {c.className}</option>)}</select></label>}
    <label>開始日<input type="date" name="from" /></label><label>最終日<input type="date" name="until" /></label><button>検索</button>
    {teacher && <button type="button" className="secondary" onClick={e=>{
      const form=e.currentTarget.form;
      const until=form?.elements.namedItem("until");
      if (form && until instanceof HTMLInputElement) {
        until.value=today();
        form.requestSubmit();
      }
    }}>今日まで</button>}
  </form>}
    {!teacher && <button className="secondary compact" onClick={() => setRevision(x => x + 1)}>申請状況を更新</button>}
    {error && <p role="alert" className="error">{error}</p>}{data === null && !error && <p aria-busy="true">履歴を読み込んでいます…</p>}
    {data && !error && <>{teacher && data.total > 0 && <RegisterDownload query={query} />}<p aria-live="polite">{data.total}件 / {page}ページ{teacher && data.total>0 && "（全"+Math.ceil(data.total/data.pageSize)+"ページ）"}</p><div className={`table-scroll ${teacher ? "" : styles.studentTable}`}><table><thead><tr><th>授業日</th><th>科目</th>{teacher && <th>学生</th>}<th>状態</th><th>初回登録</th><th>備考</th>{teacher && <th>確認</th>}</tr></thead><tbody>{data.items.map((r, i) => <tr key={`${r.lessonId}-${r.attendanceId ?? i}`}><td>{r.lessonDate}<br />{r.periodNo == null ? "臨時" : r.periodNo + "時限"}　{time(r.startsAt).slice(0, 5)}</td><td>{r.subjectName}</td>{teacher && <td>{r.studentNo}<br />{r.displayName}</td>}<td>{r.executionStatus === "CANCELLED" ? "休講" : r.attendanceState === "NOT_STARTED" ? <span className="badge">{teacher && r.lessonDate>today() ? "授業予定" : "未開始"}</span> : <AttendanceBadge value={r.statusCode} late={r.isLate} early={r.isEarlyLeave} />}<br /><small>{r.attendanceState === "FINALIZED" ? "確定済み" : "未確定"}</small></td><td>{registration(r)}</td><td style={{ whiteSpace: "normal", minWidth: 140 }}>{r.remarks ?? "—"}</td>{teacher && <td><Link href={`/teacher/lessons/${r.lessonId}`}>名簿・訂正</Link>{r.attendanceId && <button className="secondary compact" onClick={() => setAudit(r.attendanceId)}>変更履歴</button>}</td>}</tr>)}</tbody></table></div>{!teacher && <div className={styles.cards}>{data.items.map((r,i) => <article data-lesson-id={r.lessonId} className={styles.card} key={`${r.lessonId}-${i}`}><h3>{r.lessonDate} / {r.periodNo == null ? "臨時" : r.periodNo + "時限"}　{time(r.startsAt).slice(0, 5)}</h3><p>{r.subjectName}</p>{r.executionStatus === "CANCELLED" ? <p>休講</p> : r.attendanceState === "NOT_STARTED" ? <span className="badge">未開始</span> : <AttendanceBadge value={r.statusCode} late={r.isLate} early={r.isEarlyLeave} />}<p className="muted">{r.attendanceState === "FINALIZED" ? "確定済み" : "未確定"} / 初回登録 {registration(r)}</p>{r.remarks && <p>備考：{r.remarks}</p>}
      <RequestCorrection key={r.attendanceId} row={r} refresh={() => setRevision(v => v + 1)} /></article>)}</div>}{data.items.length === 0 && <p>条件に合う出席情報はありません。</p>}<div className="actions"><button className="secondary" disabled={page === 1} onClick={() => setPage(p => p - 1)}>前へ</button><button className="secondary" disabled={page * data.pageSize >= data.total} onClick={() => setPage(p => p + 1)}>次へ</button></div></>}
    {audit && <AuditDialog key={audit} attendanceId={audit} onClose={() => setAudit(null)} />}</section>;
}
