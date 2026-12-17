"use client";
import { useInbox } from "@/components/notices/Inbox";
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

const lessonDate = new Intl.DateTimeFormat("ja-JP", { year:"numeric", month:"long", timeZone: "Asia/Tokyo" });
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
    .sort((a,b)=>Date.parse(a.startsAt)-Date.parse(b.startsAt));
  const inbox = useInbox();
  const active = shown.find(item=>current(item) && item.attendanceState!=="FINALIZED")
    ?? shown.find(item=>item.attendanceState==="OPEN" && item.executionStatus!=="CANCELLED")
    ?? shown.find(item=>item.executionStatus!=="CANCELLED" && item.attendanceState==="NOT_STARTED" && Date.parse(item.startsAt)>now);
  const focus = date===today() && !loading && !error ? active : undefined;
  const selected = new Date(date+"T00:00:00Z");
  function offset(days:number) {
    return new Date(selected.getTime()+days*86400000).toISOString().slice(0,10);
  }
  function chooseDate(value:string) {
    if (!value || date === value) return;
    setLoading(true);
    setCourse("");
    setDate(value);
  }
  return <>
    <div className={styles.homeTitle}>
      <h1>担当授業</h1>
      <div className={styles.dateActions}>
        {inbox.unread>0 && <Link className={styles.noticeLink} href="/notices">
        <svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" aria-hidden="true">
          <path d="M18 8a6 6 0 0 0-12 0c0 7-3 7-3 9h18c0-2-3-2-3-9m-8 12a2 2 0 0 0 4 0"/>
        </svg>
        お知らせ <b>未読 {inbox.unread}</b>
      </Link>}
      </div>
    </div>
    <div className={styles.calendarHead}>
      <h2 aria-live="polite">{lessonDate.format(selected)}</h2>
      <div className={styles.dateActions}>
        <button className="secondary" onClick={()=>chooseDate(today())}>今日</button>
        <input type="date" aria-label="表示日" required value={date} min="0002-01-01" max="9998-12-31" onChange={e=>{if(e.currentTarget.validity.valid) chooseDate(e.target.value);}} />
      </div>
    </div>
    <nav className={styles.week} aria-label="週の授業日">
      <button aria-label="前の週" disabled={date<"0002-01-08"} onClick={()=>chooseDate(offset(-7))}>‹</button>
      {Array.from("月火水木金土日",(day,i)=>{
        const value=offset(i-(selected.getUTCDay()+6)%7);
        return <button key={value} aria-label={value+" "+day+"曜日"} aria-pressed={date===value}
          aria-current={value===today()?"date":undefined} disabled={value<"0002-01-01" || value>"9998-12-31"} onClick={()=>chooseDate(value)}>
          {day}<strong>{value.slice(-2)==="01"?Number(value.slice(5,7))+"/":""}{Number(value.slice(-2))}</strong>
        </button>;
      })}
      <button aria-label="次の週" disabled={date>"9998-12-24"} onClick={()=>chooseDate(offset(7))}>›</button>
    </nav>
    <section aria-labelledby="schedule-title">
      <div className={styles.scheduleBar}>
        <h2 id="schedule-title">{date === today() ? "本日の授業" : "この日の授業"}</h2>
        <div className={styles.scheduleFilters}>
        <select aria-label="科目" value={course} onChange={e => setCourse(e.target.value)}>
          <option value="">すべての科目</option>
          {[...new Map(items.map(item => [item.courseId, item])).values()].map(item =>
            <option key={item.courseId} value={item.courseId}>{item.subjectName} / {item.className}</option>)}
        </select>
        <button className="secondary" disabled={loading} onClick={() => { setLoading(true); setVersion(v => v + 1); }}>更新</button>
        </div>
      </div>
      {error && <p className="error" role="alert">{error}</p>}
      {loading ? <p aria-busy="true">授業を読み込んでいます…</p> : !error && (
        shown.length === 0 ? <p>この日の担当授業はありません。</p> :
          <div className={styles.schedule}>
            <div className={styles.scheduleHead} aria-hidden="true">
              <span>時限・時間</span><span>科目</span><span>クラス・教室</span><span>授業状態</span><span>出席受付</span><span>操作</span>
            </div>
            {shown.map(item => <article className={styles.scheduleRow} data-current={current(item)||undefined} key={item.lessonId} aria-labelledby={`lesson-${item.lessonId}`}>
              <div className={styles.lessonTime}>{item.periodNo ? `${item.periodNo}時限` : "臨時授業"} <span>{lessonTime.format(new Date(item.startsAt))}〜{lessonTime.format(new Date(item.endsAt))}</span></div>
              <h3 id={`lesson-${item.lessonId}`}>{item.subjectName}</h3>
              <span className="muted">{item.className} <br/>{item.classroomName??"教室未定"}</span>
              <span className={styles.phase}>
                {item.executionStatus==="CANCELLED" ? "休講" : current(item) ? "授業中" :
                  Date.parse(item.endsAt)<=now ? "授業終了" : item===focus ? "次の授業" : "授業前"}
              </span>
              <div className={styles.reception}>
                {item.executionStatus==="CANCELLED" ? <span className="badge">対象外</span> : item.attendanceState==="NOT_STARTED" ?
                  <span className="badge">{Date.parse(item.endsAt)<=now?"未受付":"受付前"}</span> : <StateBadge value={item.attendanceState} />}
              </div>
              <Link className={`button ${item===focus || item.attendanceState === "OPEN" ? "" : "secondary"}`} href={`/teacher/lessons/${item.lessonId}`}>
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
    <RequestInbox key={version} />
    <UnfinishedLessons version={version} />
    <AttendanceAlerts scope="teacher" />
  </>;
}
