"use client";
import { useState } from "react";
import SummaryPanel from "@/components/common/SummaryPanel";
import AttendanceHistory from "@/components/common/AttendanceHistory";
import styles from "@/components/student/StudentUi.module.css";
export default function StudentCoursePage({ courseId }: { courseId: string }) {
  const [tab, setTab] = useState("summary");
  return <>
    <h1>科目別の出席状況</h1>
    <div className={styles.toggle} role="group" aria-label="表示切替">
      <button aria-pressed={tab === "summary"} onClick={() => setTab("summary")}>集計</button>
      <button aria-pressed={tab === "history"} onClick={() => setTab("history")}>履歴</button>
    </div>
    {tab === "summary" ? <SummaryPanel student endpoint={`/api/student/courses/${courseId}/summary`} /> :
      <AttendanceHistory courseId={courseId} />}
  </>;
}
