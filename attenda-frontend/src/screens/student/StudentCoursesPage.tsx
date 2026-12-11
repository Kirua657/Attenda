"use client";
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
    <h1>対象科目一覧</h1>
    <Link className={styles.textLink} href="/student/history">すべての出席履歴を見る</Link>
    {error && <p className="error" role="alert">{error}</p>}
    {items === null && !error && <p aria-busy="true">科目を取得しています…</p>}
    {items?.length === 0 && <p className={styles.card}>対象科目はありません。</p>}
    <div className={styles.stack}>
      {[...terms].map(([term,courses])=>{
        const rows=courses.map(c=>summaries[c.courseId]);
        const ready=rows.every(Boolean);
        const total=rows.reduce((sum,r)=>sum+(r?.effectivePeriods??0),0);
        const attended=rows.reduce((sum,r)=>sum+Math.max(0,(r?.effectivePeriods??0)-(r?.convertedAbsentCount??0)),0);
        return <section key={term} className={styles.stack}>
          <h2>{term}</h2>
          <p className={styles.card}>学期全体の出席率（暫定）<br/><strong>{!ready?(error?"取得できません":"集計中…"):total?(attended*100/total).toFixed(1)+"%　"+attended+" / "+total+"時限":"確定した授業がありません"}</strong></p>
          {courses.map(course => (
        <article className={styles.card} key={course.courseId}>
          <p className={styles.date}>{course.courseCode}</p>
          <h2>{course.subjectName}</h2>
          {summaries[course.courseId]&&<strong>{summaries[course.courseId].currentRate===null?"未集計":summaries[course.courseId].currentRate?.toFixed(1)+"%"}</strong>}
          <p className={styles.meta}>{course.academicYear}年度 {course.termName} ／ {course.className}</p>
          {course.teacherName && <p className={styles.meta}>担当 {course.teacherName}</p>}
          <Link className={styles.textLink} href={`/student/courses/${course.courseId}`}>出席状況と履歴を見る <span aria-hidden="true"> →</span></Link>
        </article>
          ))}
        </section>;
      })}
    </div>
  </>;
}
