"use client";
import { termTotals } from "./termTotals";
import Link from "next/link";
import { useEffect, useState } from "react";
import styles from "@/components/student/StudentUi.module.css";
import { api, errorMessage } from "@/lib/api";
import type { Course, Summary } from "@/types/reporting";
export default function StudentCoursesPage() {
  const [items, setItems] = useState<Course[] | null>(null), [error, setError] = useState("");
  const [summaries,setSummaries]=useState<Record<string,Summary>>({});
  useEffect(()=>{
    if(!items)return;
    const controller=new AbortController();
    async function load(course:Course){
      const result=await api<Summary>("/api/student/courses/"+course.courseId+"/summary",{signal:controller.signal});
      if(!controller.signal.aborted)setSummaries(previous=>({...previous,[course.courseId]:result}));
    }
    Promise.all(items.map(load)).catch(e=>{if(!controller.signal.aborted)setError(errorMessage(e))});
    return ()=>controller.abort();
  },[items]);
  const terms=Map.groupBy(items??[],c=>c.academicYear+"年度 "+c.termName);
  useEffect(() => { const c = new AbortController(); api<{ items: Course[] }>("/api/student/courses", { signal: c.signal }).then(r => setItems(r.items)).catch(e => { if (!c.signal.aborted) setError(errorMessage(e)); }); return () => c.abort(); }, []);
  return <>
    <div className={styles.pageTitle}>
      <h1>出席状況</h1>
      <Link href="/student/history">全履歴を見る <span aria-hidden="true">›</span></Link>
    </div>
    {error && <p className="error" role="alert">{error}</p>}
    {items === null && !error && <p aria-busy="true">科目を取得しています…</p>}
    {items?.length === 0 && <p className={styles.card}>対象科目はありません。</p>}
    {[...terms].map(([term,courses]) => {
      const rows = courses.map(c => summaries[c.courseId]);
      const ready = rows.every(Boolean);
      const { total, attended, rate, absent, late } = termTotals(rows.filter(Boolean));
      return <section className={styles.termSection} key={term}>
        <div className={styles.overview}>
          <div>
            <h2>{term}</h2>
            <p>学期全体の出席率（暫定）</p>
            {ready && total > 0 && <div className={styles.termCounts}>
              <span>出席 <b>{attended}/{total}</b> 時限</span>
              <span>遅刻 {late}回</span><span>換算欠課 {absent}回</span>
            </div>}
          </div>
          {ready && rate !== null ? <div className={styles.ring}>
            <svg viewBox="0 0 100 100" aria-hidden="true">
              <circle cx="50" cy="50" r="45" stroke="#ffffff38"/>
              <circle cx="50" cy="50" r="45" stroke="#89f5d6" pathLength="100"
                strokeDasharray={rate + " 100"} transform="rotate(-90 50 50)"/>
            </svg>
            <strong>{rate}%</strong>
          </div> : <span>{ready ? "未集計" : error ? "取得失敗" : "集計中…"}</span>}
        </div>
        <h2 className={styles.courseHeading}>科目別の出席率 <small>{courses.length}科目</small></h2>
        <div className={styles.courseList}>
          {courses.map(course => <CourseRow key={course.courseId} course={course}
            summary={summaries[course.courseId]} failed={!!error} />)}
        </div>
      </section>;
    })}
  </>;
}

function CourseRow({course, summary, failed}: {course: Course; summary?: Summary; failed: boolean}) {
  const rate = summary?.currentRate;
  const remaining = summary?.remainingFullAbsences;
  const low = summary?.belowRequiredRate;
  return <article data-low={low || undefined}>
    <Link className={styles.courseRow} href={`/student/courses/${course.courseId}`}
      title={course.courseCode} aria-label={course.subjectName + "の出席状況と履歴を見る"}>
      <div className={styles.courseLine}>
        <h3>{course.subjectName}</h3>
        <strong>{!summary ? failed ? "取得失敗" : "…" : rate == null ? "未集計" : rate.toFixed(1) + "%"}</strong>
      </div>
      {rate != null && <div className={styles.track} aria-hidden="true"><span style={{width: rate + "%"}} /></div>}
      <div className={styles.courseInfo}>
        <span>{[course.className, course.teacherName].filter(Boolean).join(" · ")}</span>
        {low && <b>基準未満</b>}
        {summary && <span>{remaining == null ? (summary.effectivePeriods ?
          `出席 ${Math.max(0, summary.effectivePeriods - summary.convertedAbsentCount)} / ${summary.effectivePeriods} 時限` : "集計対象なし") :
          summary.remainingTargetPeriods === 0 ? "残り授業なし" : `欠課あと${remaining}時限（見込み）`}</span>}
      </div>
      <span className={styles.arrow} aria-hidden="true">›</span>
    </Link>
  </article>;
}
