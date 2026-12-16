"use client";
import Link from "next/link";
import { useEffect, useMemo, useState } from "react";
import { api, errorMessage } from "@/lib/api";
import type { DayCount, HomeroomCourse, HomeroomLesson, HomeroomTerm } from "@/types/homeroom";
import styles from "./Homeroom.module.css";

/** 0.1単位の整数を「0.4」のように表示する。 */
export function tenths(points: number) { return (points / 10).toFixed(1); }

type Kind = "present" | "late" | "absent" | "approved" | "pending" | "cancelled";
const KIND_LABEL: Record<Kind, string> = { present: "出席", late: "遅刻・早退", absent: "欠課", approved: "公認欠席", pending: "未確定", cancelled: "休講" };
function kindOf(l: HomeroomLesson): Kind {
  if (l.executionStatus === "CANCELLED") return "cancelled";
  if (l.attendanceState !== "FINALIZED" || !l.effectiveStatus || l.effectiveStatus === "PENDING") return "pending";
  if (l.effectiveStatus === "ABSENT") return "absent";
  if (l.effectiveStatus === "APPROVED_ABSENCE" || l.effectiveStatus === "SPECIAL_ABSENCE") return "approved";
  return l.isLate || l.isEarlyLeave ? "late" : "present";
}
function chipText(l: HomeroomLesson, kind: Kind) {
  const detail = kind === "late" ? [l.isLate && "遅刻", l.isEarlyLeave && "早退"].filter(Boolean).join("・")
    : kind === "absent" && l.isEarlyLeave ? "欠課（早退）" : KIND_LABEL[kind];
  return `${l.periodNo ? `${l.periodNo}限 ` : ""}${l.subjectName}：${detail}`;
}
const pad = (n: number) => String(n).padStart(2, "0");
const ymd = (d: Date) => `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
const month = (s: string) => s.slice(0, 7);
function shiftMonth(m: string, delta: number) { const [y, mo] = m.split("-").map(Number); const d = new Date(y, mo - 1 + delta, 1); return `${d.getFullYear()}-${pad(d.getMonth() + 1)}`; }

function Calendar({ lessons, term }: { lessons: HomeroomLesson[]; term: HomeroomTerm }) {
  const first = month(term.startsOn), last = month(term.endsOn);
  const today = month(ymd(new Date()));
  const [current, setCurrent] = useState(today < first ? first : today > last ? last : today);
  const byDay = useMemo(() => {
    const map = new Map<string, HomeroomLesson[]>();
    for (const l of lessons) { const k = l.lessonDate.slice(0, 10); map.set(k, [...(map.get(k) ?? []), l]); }
    return map;
  }, [lessons]);
  const [y, m] = current.split("-").map(Number);
  const start = new Date(y, m - 1, 1), offset = (start.getDay() + 6) % 7; // 月曜始まり
  const days = new Date(y, m, 0).getDate();
  const cells: (string | null)[] = [...Array(offset).fill(null), ...Array.from({ length: days }, (_, i) => `${current}-${pad(i + 1)}`)];
  while (cells.length % 7) cells.push(null);
  return <section className="panel">
    <div className={styles.calendarHead}>
      <h2>出欠カレンダー</h2>
      <div className={styles.monthNav}>
        <button className="secondary compact" disabled={current <= first} onClick={() => setCurrent(shiftMonth(current, -1))}>前の月</button>
        <strong>{y}年{m}月</strong>
        <button className="secondary compact" disabled={current >= last} onClick={() => setCurrent(shiftMonth(current, 1))}>次の月</button>
      </div>
    </div>
    <ul className={styles.legend} aria-label="色の見方">
      {(["present", "late", "absent", "approved", "pending"] as Kind[]).map(k => <li key={k}><span className={`${styles.chip} ${styles[k]}`}>{KIND_LABEL[k]}</span></li>)}
    </ul>
    <div className={styles.calendar} role="table" aria-label={`${y}年${m}月の出欠`}>
      <div role="row" className={styles.weekRow}>{["月", "火", "水", "木", "金", "土", "日"].map(d => <div role="columnheader" key={d} className={styles.weekday}>{d}</div>)}</div>
      {Array.from({ length: cells.length / 7 }, (_, w) => <div role="row" key={w} className={styles.weekRow}>
        {cells.slice(w * 7, w * 7 + 7).map((date, i) => {
          const items = date ? byDay.get(date) ?? [] : [];
          const outside = !date || date < term.startsOn || date > term.endsOn;
          return <div role="cell" key={i} className={`${styles.day} ${outside ? styles.outside : ""}`}>
            {date && <span className={styles.dayNo}>{Number(date.slice(8))}</span>}
            {items.map(l => { const k = kindOf(l); return <span key={l.lessonId} className={`${styles.chip} ${styles[k]}`} title={chipText(l, k)}>{chipText(l, k)}</span>; })}
          </div>;
        })}
      </div>)}
    </div>
  </section>;
}

export default function HomeroomStudentPage({ studentId, termId, classId }: { studentId: string; termId: string; classId: string }) {
  const [data, setData] = useState<{ student: { studentNo: string; displayName: string }; term: HomeroomTerm; days: DayCount; courses: HomeroomCourse[]; lessons: HomeroomLesson[] } | null>(null);
  const [error, setError] = useState("");
  useEffect(() => {
    const c = new AbortController();
    api<NonNullable<typeof data>>(`/api/teacher/homeroom/students/${studentId}?termId=${termId}`, { signal: c.signal })
      .then(setData).catch(e => { if (!c.signal.aborted) setError(errorMessage(e)); });
    return () => c.abort();
  }, [studentId, termId]);
  const back = `/teacher/homeroom${classId ? `?classId=${classId}&termId=${termId}` : ""}`;
  if (error) return <><Link href={back}>担任クラスへ戻る</Link><p role="alert" className="error">{error}</p></>;
  if (!data) return <p aria-busy="true">読み込んでいます…</p>;
  const { student, term, days, courses, lessons } = data;
  return <>
    <Link href={back}>担任クラスへ戻る</Link>
    <h1>{student.studentNo} {student.displayName}</h1>
    <p className="muted">{term.academicYear}年度 {term.termName}（{term.startsOn}〜{term.endsOn}）・閲覧のみ</p>
    <dl className={styles.metrics}>
      <div><dt>出席日数</dt><dd>{days.attendanceDays}<small>/ {days.lessonDays}日</small></dd></div>
      <div><dt>欠席日数</dt><dd>{days.absenceDays}<small>日</small></dd></div>
      <div><dt>累計（0.9で1日）</dt><dd>{tenths(days.points)}<small>あと{tenths(9 - days.remainderPoints)}で次の1日</small></dd></div>
      <div><dt>欠課 / 遅刻 / 早退</dt><dd>{days.absentPeriods}<small>/ {days.lateCount} / {days.earlyLeaveCount}</small></dd></div>
      <div><dt>公認欠席</dt><dd>{days.approvedAbsencePeriods}<small>コマ（数えない）</small></dd></div>
    </dl>
    {days.pendingPeriods > 0 && <p className="muted">まだ確定していない授業が{days.pendingPeriods}コマあります。確定すると日数に入ります。</p>}
    <section className="panel">
      <h2>科目ごとの出席</h2>
      {courses.length === 0 ? <p className="muted">この学期に履修している科目がありません。</p> : <div className={styles.tableWrap}><table>
        <thead><tr><th>科目</th><th>担当</th><th>確定コマ</th><th>出席</th><th>欠課</th><th>遅刻</th><th>早退</th><th>公認欠席</th><th>換算欠課</th><th>欠課の上限</th><th>出席率</th></tr></thead>
        <tbody>{courses.map(c => <tr key={c.courseId} className={c.remainingAbsences !== null && c.remainingAbsences <= 1 ? styles.warnRow : undefined}>
          <td>{c.subjectName}<small className="muted"> {c.courseCode}</small></td><td>{c.teacherName}</td>
          <td>{c.finalizedPeriods}/{c.plannedTotalPeriods}</td><td>{c.presentCount}</td><td>{c.rawAbsentCount}</td><td>{c.lateCount}</td><td>{c.earlyLeaveCount}</td><td>{c.approvedAbsenceCount}</td>
          <td>{c.convertedAbsentCount}</td>
          <td>{c.absenceLimit ?? "—"}{c.remainingAbsences !== null && <small className="muted">（残り{Math.max(0, c.remainingAbsences)}）</small>}</td>
          <td>{c.currentRate === null ? "—" : `${c.currentRate.toFixed(1)}%`}</td>
        </tr>)}</tbody>
      </table></div>}
    </section>
    <Calendar lessons={lessons} term={term} />
  </>;
}
