"use client";
import { useLessonClock } from "./useLessonClock";
import RequestInbox from "@/components/teacher/RequestInbox";
import UnfinishedLessons from "./UnfinishedLessons";
import Link from "next/link";
import { useEffect, useState } from "react";
import type { Lesson } from "@/types/attendance";
import { teacherApi } from "@/lib/teacher-api";
import { errorMessage } from "@/lib/api";
import { today } from "@/lib/date";
import { StateBadge } from "@/components/common/StatusBadge";
import styles from "./TeacherUi.module.css";
import AttendanceAlerts from "@/components/common/AttendanceAlerts";

const lessonDate = new Intl.DateTimeFormat("ja-JP", { dateStyle: "full", timeZone: "Asia/Tokyo" });
const lessonTime = new Intl.DateTimeFormat("ja-JP", { hour: "2-digit", minute: "2-digit", timeZone: "Asia/Tokyo" });
export default function TeacherHomePage() {
  const [date, setDate] = useState(today), [items, setItems] = useState<Lesson[]>([]), [error, setError] = useState("");
  const now = useLessonClock();
  const [course, setCourse] = useState("");
  const [loading, setLoading] = useState(true), [version, setVersion] = useState(0);
  useEffect(() => {
    const ctrl = new AbortController();
    teacherApi.lessons(date, ctrl.signal).then(r => { setItems(r.items); setError(""); }).catch(e => { if (!ctrl.signal.aborted) setError(errorMessage(e)); }).finally(() => { if (!ctrl.signal.aborted) setLoading(false); });
    return () => ctrl.abort();
  }, [date, version]);
  const current = (item:Lesson) => item.executionStatus !== "CANCELLED" && Date.parse(item.startsAt)<=now && now<Date.parse(item.endsAt);
  const shown = items.filter(item => !course || item.courseId === course)
    .sort((a,b)=>Number(current(b))-Number(current(a)));
  const openCount = items.filter(item => item.attendanceState === "OPEN").length;
  const waitingCount = items.filter(item => item.attendanceState === "CLOSED").length;
  const counts = [["担当授業", items.length], ["受付中", openCount], ["確定待ち", waitingCount]] as const;
  return <>
    <h1>担当授業</h1>
    <p className="muted">{lessonDate.format(new Date(`${date}T00:00:00+09:00`))}</p>
    {!loading && !error && <dl className={styles.metrics}>
      {counts.map(([label, count]) => <div key={label}><dt>{label}</dt><dd>{count}<small>件</small></dd></div>)}
    </dl>}
    <RequestInbox key={version} />
    <UnfinishedLessons version={version} />
    <AttendanceAlerts scope="teacher" />
    <section className="panel" aria-labelledby="schedule-title">
      <h2 id="schedule-title">{date === today() ? "本日の授業" : "この日の授業"}</h2>
      <div className={`toolbar ${styles.scheduleFilters}`}>
        <label>表示日<input type="date" required value={date} onChange={e => {
          if (!e.target.value || !e.currentTarget.validity.valid) return;
          setLoading(true);
          setDate(e.target.value);
          setCourse("");
        }} /></label>
        <label>科目<select value={course} onChange={e => setCourse(e.target.value)}>
          <option value="">すべて</option>
          {[...new Map(items.map(item => [item.courseId, item])).values()].map(item =>
            <option key={item.courseId} value={item.courseId}>{item.subjectName} / {item.className}</option>)}
        </select></label>
        <button className="secondary" onClick={() => { setLoading(true); setVersion(v => v + 1); }}>更新</button>
      </div>
      {error && <p className="error" role="alert">{error}</p>}
      {loading ? <p aria-busy="true">授業を読み込んでいます…</p> : !error && (
        shown.length === 0 ? <p>この日の担当授業はありません。</p> :
          <div className={styles.schedule}>
            <div className={styles.scheduleHead} aria-hidden="true">
              <span>時限・時間</span><span>科目</span><span>クラス</span><span>受付状態</span><span>操作</span>
            </div>
            {shown.map(item => <article className={styles.scheduleRow} key={item.lessonId} aria-labelledby={`lesson-${item.lessonId}`}>
              <div className={styles.lessonTime}>{item.periodNo ? `${item.periodNo}時限` : "臨時授業"} <span>{lessonTime.format(new Date(item.startsAt))}〜{lessonTime.format(new Date(item.endsAt))}</span></div>
              <h3 id={`lesson-${item.lessonId}`}>{current(item)&&<span className="badge">授業中</span>} {item.subjectName}</h3>
              <span className="muted">{item.className}</span>
              <div>{item.executionStatus === "CANCELLED" ? <span className="badge">休講</span> : <StateBadge value={item.attendanceState} />}</div>
              <Link className={`button ${item.attendanceState === "OPEN" ? "" : "secondary"}`} href={`/teacher/lessons/${item.lessonId}`}>
                {item.executionStatus === "CANCELLED" ? "休講情報を見る" :
                  item.attendanceState === "FINALIZED" ? "出席記録を見る" :
                  item.attendanceState === "CLOSED" ? "出席を確認する" :
                  item.attendanceState === "OPEN" ? "受付状況を見る" :
                  Date.parse(item.endsAt) <= now ? "事後入力へ" : date > today() ? "授業予定を見る" : "出席受付を開く"}
              </Link>
            </article>)}
          </div>
      )}
    </section>
  </>;
}
