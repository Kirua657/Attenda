"use client";
import Link from "next/link";
import { useEffect, useState } from "react";
import { api, errorMessage } from "@/lib/api";
import type { Lesson } from "@/types/attendance";

export default function UnfinishedLessons({ version }: { version: number }) {
  const [items, setItems] = useState<Lesson[]>([]);
  const [error, setError] = useState("");
  useEffect(() => {
    const ctrl = new AbortController();
    async function load() {
      if (document.hidden) return;
      try {
        const result = await api<{items: Lesson[]}>("/api/teacher/lessons/unfinished", { signal: ctrl.signal });
        if (!ctrl.signal.aborted) { setItems(result.items); setError(""); }
      } catch (e) { if (!ctrl.signal.aborted) setError(errorMessage(e)); }
    }
    void load();
    const timer = window.setInterval(load, 60000);
    document.addEventListener("visibilitychange", load);
    return () => { ctrl.abort(); window.clearInterval(timer); document.removeEventListener("visibilitychange", load); };
  }, [version]);
  if (error) return <p role="alert" className="error">未確定授業を取得できません。{error}</p>;
  if (!items.length) return null;
  return <details className="inbox">
    <summary>未確定の授業<span className="faculty-count">{items.length}件</span><span>全日程</span></summary>
    <ul>{items.map(item => <li key={item.lessonId}>
      <div><strong>{item.subjectName}</strong><small>{item.lessonDate} ｜ {item.periodNo ? item.periodNo + "限" : "臨時"} ｜ {item.className}</small></div>
      <Link href={`/teacher/lessons/${item.lessonId}`}>{item.attendanceState === "NOT_STARTED" ? "事後入力へ" : "確定前の確認"}</Link>
    </li>)}</ul>
  </details>;
}
