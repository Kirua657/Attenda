"use client";
import Link from "next/link";
import { useEffect, useState } from "react";
import styles from "@/components/student/StudentUi.module.css";
import { api, errorMessage } from "@/lib/api";
import type { Course } from "@/types/reporting";
export default function StudentCoursesPage() {
  const [items, setItems] = useState<Course[] | null>(null), [error, setError] = useState("");
  useEffect(() => { const c = new AbortController(); api<{ items: Course[] }>("/api/student/courses", { signal: c.signal }).then(r => setItems(r.items)).catch(e => { if (!c.signal.aborted) setError(errorMessage(e)); }); return () => c.abort(); }, []);
  return <>
    <h1>対象科目一覧</h1>
    <Link className={styles.textLink} href="/student/history">すべての出席履歴を見る</Link>
    {error && <p className="error" role="alert">{error}</p>}
    {items === null && !error && <p aria-busy="true">科目を取得しています…</p>}
    {items?.length === 0 && <p className={styles.card}>対象科目はありません。</p>}
    <div className={styles.stack}>
      {items?.map(course => (
        <article className={styles.card} key={course.courseId}>
          <p className={styles.date}>{course.courseCode}</p>
          <h2>{course.subjectName}</h2>
          <p className={styles.meta}>{course.academicYear}年度 {course.termName} ／ {course.className}</p>
          {course.teacherName && <p className={styles.meta}>担当 {course.teacherName}</p>}
          <Link className={styles.textLink} href={`/student/courses/${course.courseId}`}>出席状況と履歴を見る <span aria-hidden="true"> →</span></Link>
        </article>
      ))}
    </div>
  </>;
}
