"use client";
import { useEffect, useState } from "react";
import { api, errorMessage } from "@/lib/api";
import type { Course } from "@/types/reporting";
import AttendanceHistory from "@/components/common/AttendanceHistory";
import SummaryPanel from "@/components/common/SummaryPanel";
import styles from "./TeacherUi.module.css";
function Students({ courseId }: { courseId: string }) {
  const [items, setItems] = useState<{ studentId: string; studentNo: string; displayName: string }[]>([]), [student, setStudent] = useState(""), [error, setError] = useState("");
  useEffect(() => { const c = new AbortController(); api<{ items: typeof items }>(`/api/teacher/courses/${courseId}/students`, { signal: c.signal }).then(r => setItems(r.items)).catch(e => { if (!c.signal.aborted) setError(errorMessage(e)); }); return () => c.abort(); }, [courseId]);
  return <><label>集計する学生<select value={student} onChange={e => setStudent(e.target.value)}><option value="">学生を選択</option>{items.map(s => <option key={s.studentId} value={s.studentId}>{s.studentNo} {s.displayName}</option>)}</select></label>{error && <p role="alert" className="error">{error}</p>}{student && <SummaryPanel key={`${courseId}-${student}`} endpoint={`/api/teacher/courses/${courseId}/students/${student}/summary`} />}</>;
}
export default function TeacherHistoryPage() {
  const [summary,setSummary]=useState(false);
  const [courses, setCourses] = useState<Course[]>([]), [course, setCourse] = useState(""), [error, setError] = useState("");
  useEffect(() => { const c = new AbortController(); api<{ items: Course[] }>("/api/teacher/courses", { signal: c.signal }).then(r => setCourses(r.items)).catch(e => { if (!c.signal.aborted) setError(errorMessage(e)); }); return () => c.abort(); }, []);
  return <>
    <h1>出席履歴・科目別集計</h1>
    <div className="faculty-tabs" role="group" aria-label="出席情報の切り替え">
      <button aria-pressed={!summary} aria-controls="records" onClick={()=>setSummary(false)}>出席履歴</button>
      <button aria-pressed={summary} aria-controls="totals" onClick={()=>setSummary(true)}>科目別集計</button>
    </div>
    <div id="records" hidden={summary}><AttendanceHistory teacher /></div>
    <section id="totals" className="panel" hidden={!summary}>
      <h2>学生の科目別集計</h2>
      <div className={styles.reportPicker}>
        <label>担当科目<select value={course} onChange={e => setCourse(e.target.value)}>
          <option value="">科目を選択</option>
          {courses.map(c => <option key={c.courseId} value={c.courseId}>{c.subjectName} / {c.termName} / {c.className}</option>)}
        </select></label>
      </div>
      {error && <p role="alert" className="error">{error}</p>}
      {course ? <Students key={course} courseId={course} /> : <p className="muted">担当科目を選ぶと、履修者ごとの出席率と欠課回数を確認できます。</p>}
    </section>

  </>;
}
