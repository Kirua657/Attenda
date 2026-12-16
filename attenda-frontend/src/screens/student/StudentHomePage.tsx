"use client";
import Link from "next/link";
import { useEffect, useState } from "react";
import type { Lesson } from "@/types/attendance";
import { studentApi } from "@/lib/student-api";
import { errorMessage } from "@/lib/api";
import { today } from "@/lib/date";
import { AttendanceBadge, StateBadge } from "@/components/common/StatusBadge";
import { useAuth } from "@/components/common/AuthProvider";
import { useLessonClock } from "../teacher/useLessonClock";
import styles from "@/components/student/StudentUi.module.css";
import AttendanceAlerts from "@/components/common/AttendanceAlerts";

const dateLabel = new Intl.DateTimeFormat("ja-JP", { month: "long", day: "numeric", weekday: "short", timeZone: "Asia/Tokyo" });
const lessonClock = new Intl.DateTimeFormat("ja-JP", { hour: "2-digit", minute: "2-digit", timeZone: "Asia/Tokyo" });

function scheduleTime(lesson: Lesson) {
  const period = lesson.periodNo === null ? "臨時授業" : `${lesson.periodNo}限`;
  return `${period}  ${lessonClock.format(new Date(lesson.startsAt))}〜${lessonClock.format(new Date(lesson.endsAt))}`;
}

export default function StudentHomePage() {
  const { user } = useAuth();
  const [date, setDate] = useState(today), [items, setItems] = useState<Lesson[]>([]), [error, setError] = useState("");
  const [loading, setLoading] = useState(true), [version, setVersion] = useState(0);
  useEffect(() => {
    const controller = new AbortController();
    let active = false;
    async function refresh() {
      if (active || controller.signal.aborted) return;
      active = true;
      try {
        const response = await studentApi.lessons(date, controller.signal);
        if (!controller.signal.aborted) { setItems(response.items); setError(""); }
      } catch (e) {
        if (!controller.signal.aborted) setError(errorMessage(e));
      } finally {
        active = false;
        if (!controller.signal.aborted) setLoading(false);
      }
    }
    const update = () => { if (!document.hidden && date === today()) void refresh(); };
    void refresh();
    const interval = window.setInterval(update, 10000);
    document.addEventListener("visibilitychange", update);
    return () => {
      controller.abort();
      window.clearInterval(interval);
      document.removeEventListener("visibilitychange", update);
    };
  }, [date, version]);
  const isToday = date === today();
  const receiving = isToday && !loading && !error ? items.filter(lesson =>
    lesson.executionStatus !== "CANCELLED" && lesson.attendanceState === "OPEN" && !lesson.awaitingTeacher &&
    (lesson.statusCode === null || lesson.statusCode === "PENDING")) : [];
  const active = receiving.length === 1 ? receiving[0] : null;
  const now = useLessonClock();
  const next = isToday && !loading && !error && items.find(l=>l.executionStatus!=="CANCELLED"&&Date.parse(l.startsAt)>now);
  const schedule = active ? items.filter(lesson => lesson.lessonId !== active.lessonId) : items;
  return <>
    <h1>{isToday ? "今日の授業" : "授業一覧"}</h1>
    <p className={styles.date}>{dateLabel.format(new Date(`${date}T00:00:00+09:00`))}</p>
    {user && <p className={styles.greeting}>{user.displayName}さん</p>}
    <AttendanceAlerts scope="student" />
    {isToday && <section className={styles.hero}>
      <p className={styles.heroLabel}>{receiving.length ? "出席受付中" : "出席登録"}</p>
      {active && <><h2>{active.subjectName}</h2><p className={styles.heroMeta}>{scheduleTime(active)} ／ {active.className}</p></>}
      {receiving.length !== 1 && <p className={styles.heroMeta}>
        {receiving.length > 1 ? `${receiving.length}件の授業が受付中です。` : "先生が出したQRコードを読み取ります。"}
      </p>}
      <Link className={`button ${styles.fullAction}`} href="/student/scan">QRを読み取る</Link>
    </section>}
    {next&&next!==active&&<p className={styles.card}><b>次の授業　{next.subjectName}</b><br/>{scheduleTime(next)} ／ {next.classroomName??"教室未定"}</p>}
    <section className={styles.schedule} aria-labelledby="student-schedule">
      <div className={styles.scheduleHeader}>
        <h2 id="student-schedule">{active ? "ほかの授業" : isToday ? "本日の予定" : "この日の予定"}</h2>
        <Link className={styles.textLink} href="/student/monthly">月間時間割</Link>
        <details className={styles.dateFilter}>
          <summary>表示日を変更</summary>
          <label>表示日<input type="date" value={date} onChange={e => {
            if (!e.target.value || !e.currentTarget.validity.valid) return;
            setLoading(true);
            setDate(e.target.value);
          }} required /></label>
          <button className="secondary compact" onClick={() => { setLoading(true); setVersion(value => value + 1); }}>更新</button>
        </details>
      </div>
      {error && <p className="error" role="alert">{error}</p>}
      {loading ? <p aria-busy="true">授業を読み込んでいます…</p> : !error && (
        schedule.length === 0 ? <p className={styles.card}>{active ? "ほかの授業はありません。" : "この日に対象の授業はありません。"}</p> :
          <div className={styles.stack}>{schedule.map(lesson => (
            <article className={styles.card} key={lesson.lessonId}>
              <p className={styles.meta}>{scheduleTime(lesson)} ／ {lesson.classroomName??"教室未定"}</p>
              <div className={styles.cardRow}>
                <h3>{lesson.subjectName}</h3>
                {lesson.executionStatus === "CANCELLED" ? <span className="badge">休講</span> :
                  lesson.awaitingTeacher ? <span className="badge">教員確認中（再登録不要）</span> :
                  lesson.statusCode !== null && lesson.statusCode !== "PENDING"
                    ? <AttendanceBadge value={lesson.statusCode} late={lesson.isLate} early={lesson.isEarlyLeave} />
                    : lesson.attendanceState === "NOT_STARTED"
                      ? <span className="badge">授業前</span>
                      : <StateBadge value={lesson.attendanceState} />}
              </div>
            </article>
          ))}</div>
      )}
    </section>
  </>;
}
