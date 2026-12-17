"use client";
import { Inbox, useInbox } from "@/components/notices/Inbox";
import { usePreferences } from "@/components/student/StudentPreferences";
import Link from "next/link";
import { useEffect, useState } from "react";
import type { Lesson } from "@/types/attendance";
import { studentApi } from "@/lib/student-api";
import { termTotals } from "./termTotals";
import type { Course, Summary } from "@/types/reporting";
import { api, errorMessage } from "@/lib/api";
import { today } from "@/lib/date";
import { AttendanceBadge, StateBadge } from "@/components/common/StatusBadge";
import { useLessonClock } from "../teacher/useLessonClock";
import styles from "@/components/student/StudentUi.module.css";
import AttendanceAlerts from "@/components/common/AttendanceAlerts";

const dateLabel = new Intl.DateTimeFormat("ja-JP", { month: "long", day: "numeric", weekday: "short", timeZone: "Asia/Tokyo" });
const lessonClock = new Intl.DateTimeFormat("ja-JP", { hour: "2-digit", minute: "2-digit", timeZone: "Asia/Tokyo" });

const standardPeriods = [
  ["09:15", "10:45"], ["11:00", "12:30"], ["13:30", "15:00"], ["15:15", "16:45"],
];

function daySlots(date: string, lessons: Lesson[], showGaps: boolean) {
  const slots = lessons.map(lesson => ({ periodNo: lesson.periodNo, startsAt: lesson.startsAt, endsAt: lesson.endsAt, lesson }));
  if (!showGaps) return slots;
  const gaps = standardPeriods.flatMap(([start, end], index) =>
    lessons.some(item => item.periodNo === index + 1) ? [] : [{
      periodNo: index + 1, startsAt: date + "T" + start + ":00+09:00",
      endsAt: date + "T" + end + ":00+09:00", lesson: null,
    }]);
  return [...slots, ...gaps].sort((a, b) => Date.parse(a.startsAt) - Date.parse(b.startsAt));
}

function TermAttendance({ date }: { date: string }) {
  const { values } = usePreferences();
  const [low,setLow] = useState(0);
  const [totals, setTotals] = useState<ReturnType<typeof termTotals>>();
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    const controller = new AbortController();
    const { signal } = controller;
    async function load() {
      const { items } = await api<{ items: Course[] }>("/api/student/courses", { signal });
      const current = items.filter(course => course.termStart <= date && date <= course.termEnd);
      const summaries = await Promise.all(current.map(course =>
        api<Summary>(`/api/student/courses/${course.courseId}/summary`, { signal })));
      if (!signal.aborted) {
        setTotals(termTotals(summaries));
        setLow(summaries.filter(item=>item.belowRequiredRate).length);
      }
    }
    load().catch(() => { if (!signal.aborted) setFailed(true); });
    return () => controller.abort();
  }, [date]);

  return <Link href="/student/courses" className={styles.termCard}>
    <div className={styles.termHead}>
      <h2>今学期の出席率 <small>暫定</small></h2>
      <span>科目別に見る <span aria-hidden="true">›</span></span>
    </div>
    {failed ? <p>出席率を取得できませんでした。</p> :
      !totals ? <p aria-busy="true">集計中…</p> :
      totals.rate === null ? <p>今学期の集計対象はまだありません。</p> :
      <>
        <div className={styles.termRate}>
          <strong>{totals.rate}<small>%</small></strong>
          <span aria-hidden="true"><i style={{ width: totals.rate + "%" }} /></span>
        </div>
        <div className={styles.termStats}>
          <span>出席 <b>{totals.attended}</b> / {totals.total} 時限</span>
          <span>遅刻 <b>{totals.late}</b> 回</span>
          <span>換算欠課 <b>{totals.absent}</b> 回</span>
        </div>
        {values.rateAlert && low>0 && <p><strong className={styles.rateLow}>必要出席率を下回る科目が{low}件あります</strong></p>}
      </>}
  </Link>;
}

function StudentNotices({ lessons, inbox }: { lessons: Lesson[]; inbox: ReturnType<typeof useInbox> }) {
  const notices = lessons.filter(lesson => lesson.executionStatus === "CANCELLED" || lesson.makeup || lesson.awaitingTeacher);
  return <section id="notices" className={styles.notices} aria-labelledby="student-notices">
    <div className={styles.noticeHeading}>
      <span className={styles.noticeIcon} aria-hidden="true">
        <svg viewBox="0 0 24 24" width="19" height="19" fill="none" stroke="currentColor"
          strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round">
          <path d="M18 8a6 6 0 0 0-12 0c0 7-3 7-3 9h18c0-2-3-2-3-9m-8 12a2 2 0 0 0 4 0"/>
        </svg>
      </span>
      <h2 id="student-notices">お知らせ</h2>
    </div>
    {notices.length ? <ul className={styles.noticeList}>{notices.map(lesson => (
      <li key={lesson.lessonId}>
        <span className={styles.noticeTag}>{lesson.executionStatus === "CANCELLED" ? "休講" : lesson.makeup ? "補講" : "出席確認"}</span>
        <div>
          <strong>{lesson.periodNo === null ? "" : `${lesson.periodNo}限 `}{lesson.subjectName}</strong>
          {lesson.executionStatus !== "CANCELLED" && lesson.awaitingTeacher && <p>教員が確認中です。再登録は不要です。</p>}
        </div>
      </li>
    ))}</ul> : inbox.items?.length===0 && !inbox.error && <p className={styles.noticeEmpty}>今日のお知らせはありません。</p>}
    <Inbox inbox={inbox} compact />
  </section>;
}

export default function StudentHomePage() {
  const { values } = usePreferences();
  const inbox = useInbox();
  const [date] = useState(today);
  const [items, setItems] = useState<Lesson[]>();
  const [error, setError] = useState("");
  const now = useLessonClock();
  useEffect(() => {
    const controller = new AbortController();
    let refreshing = false;
    async function refresh() {
      if (refreshing || controller.signal.aborted) return;
      refreshing = true;
      try {
        const response = await studentApi.lessons(date, controller.signal);
        if (!controller.signal.aborted) {
          setItems([...response.items].sort((a, b) => Date.parse(a.startsAt) - Date.parse(b.startsAt)));
          setError("");
        }
      } catch (error) {
        if (!controller.signal.aborted) setError(errorMessage(error));
      } finally {
        refreshing = false;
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
  }, [date]);

  const lessons = items ?? [];
  const receiving = !error && lessons.some(lesson =>
    lesson.executionStatus !== "CANCELLED" && lesson.attendanceState === "OPEN" && !lesson.awaitingTeacher &&
    (lesson.statusCode === null || lesson.statusCode === "PENDING"));
  const next = lessons.find(lesson =>
    lesson.executionStatus !== "CANCELLED" && lesson.attendanceState === "NOT_STARTED" &&
    Date.parse(lesson.startsAt) > now);

  const schedule = error ? <p className="error" role="alert">{error}</p> :
    !items ? <p className={styles.scheduleMessage} aria-busy="true">授業を読み込んでいます…</p> :
    !values.showGaps && !items.length ? <p className={styles.scheduleMessage}>今日の授業はありません。</p> :
    <div className={styles.scheduleList}>{daySlots(date, items, values.showGaps).map(({ lesson, periodNo, startsAt, endsAt }) => {
      const isNext = lesson === next;
      return <article className={styles.scheduleRow} data-next={isNext || undefined} key={lesson?.lessonId ?? "gap-" + periodNo}>
        <div className={styles.scheduleWhen}>
          <strong>{periodNo === null ? "臨時" : `${periodNo}限`}</strong>
          <div className={styles.scheduleTimes}>
            <time dateTime={startsAt}>{lessonClock.format(new Date(startsAt))}</time>
            <span aria-hidden="true">–</span>
            <time dateTime={endsAt}>{lessonClock.format(new Date(endsAt))}</time>
          </div>
        </div>
        {lesson ? <div className={styles.scheduleWhat}>
          <h2>{lesson.subjectName}</h2>
          <div className={styles.scheduleMeta}>
            <span>{lesson.classroomName ?? "教室未定"}</span>
            {lesson.executionStatus === "CANCELLED" ? <span className="badge">休講</span> :
              lesson.awaitingTeacher ? <span className="badge">教員確認中（再登録不要）</span> :
              lesson.statusCode !== null && lesson.statusCode !== "PENDING"
                ? <AttendanceBadge value={lesson.statusCode} late={lesson.isLate} early={lesson.isEarlyLeave} />
                : isNext ? <span className={styles.nextBadge}>次の授業</span>
                  : lesson.attendanceState === "NOT_STARTED"
                    ? <span className="badge">{Date.parse(lesson.startsAt) > now ? "授業前" : "未受付"}</span>
                    : <StateBadge value={lesson.attendanceState} />}
          </div>
        </div> : <div className={styles.freePeriod}>空き</div>}
      </article>;
    })}</div>;


  return <>
    <section className={styles.homeBoard} aria-labelledby="student-today">
      <div className={styles.homeBoardHead}>
        <h1 className={styles.date} id="student-today">
          <time dateTime={date}>{dateLabel.format(new Date(`${date}T00:00:00+09:00`))}</time>
        </h1>
        <a href="#notices" aria-label="お知らせへ" className={styles.bellLink}
          data-alert={inbox.unread>0 || lessons.some(item => item.executionStatus === "CANCELLED" || item.makeup || item.awaitingTeacher) || undefined}>
          <svg aria-hidden="true" viewBox="0 0 24 24" width="23" height="23" fill="none" stroke="currentColor" strokeWidth="1.7" strokeLinecap="round" strokeLinejoin="round">
            <path d="M18 8a6 6 0 0 0-12 0c0 7-3 7-3 9h18c0-2-3-2-3-9m-8 12a2 2 0 0 0 4 0"/>
          </svg>
        </a>
        <Link className={styles.accountLink} aria-label="アカウント" href="/settings">
          <svg aria-hidden="true" viewBox="0 0 24 24" width="26" height="26" fill="none"
            stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round">
            <circle cx="12" cy="12" r="10.5"/><circle cx="12" cy="8" r="3.3"/>
            <path d="M5 20v-1.5a5 5 0 0 1 5-5h4a5 5 0 0 1 5 5V20"/>
          </svg>
        </Link>
      </div>
      {receiving && <div className={styles.checkIn}>
        <span>出席受付中</span>
        <Link className="button" href="/student/scan">QRを読み取る</Link>
      </div>}
      {schedule}
    </section>
    <AttendanceAlerts scope="student" />
    <StudentNotices lessons={lessons} inbox={inbox} />
    {values.showRate && <TermAttendance date={date} />}
  </>;
}
