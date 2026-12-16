"use client";
import Link from "next/link";
import { useEffect, useState } from "react";
import { api, errorMessage } from "@/lib/api";
import type { Roster, RosterStudent } from "@/types/attendance";
import { requestLabels, type ReviewRequest } from "@/types/reporting";
import CorrectionDialog from "./CorrectionDialog";

export default function RequestInbox({ roster, onSaved }: { roster?: Roster; onSaved?: (result: Roster) => void }) {
  const [items, setItems] = useState<ReviewRequest[]>([]);
  const [selected, setSelected] = useState<{ request: ReviewRequest; student: RosterStudent } | null>(null);
  const [error, setError] = useState("");
  const [revision, setRevision] = useState(0);
  const lessonId = roster?.lesson.lessonId;
  useEffect(() => {
    const controller = new AbortController();
    async function update() {
      try {
        const data = await api<{ items: ReviewRequest[] }>(
          "/api/teacher/correction-requests" + (lessonId ? `?lessonId=${lessonId}` : ""),
          { signal: controller.signal });
        if (!controller.signal.aborted) { setItems(data.items); setError(""); }
      } catch (e) { if (!controller.signal.aborted) setError(errorMessage(e)); }
    }
    void update();
    const timer = setInterval(() => { if (!document.hidden) void update(); }, 30000);
    return () => { controller.abort(); clearInterval(timer); };
  }, [lessonId, revision]);
  if (error) return <p role="alert" className="error">{error}</p>;
  if (!items.length) return null;
  return <section className="inbox" aria-label="訂正申請">
    <h2>欠席・訂正申請　{items.length}件</h2>
    <ul>{items.map(item => <li key={item.requestId}>
      <div>
        <strong>{item.studentNo}　{item.displayName}　{requestLabels[item.requestKind]}</strong>
        <small>{item.lessonDate} ｜ {item.periodNo ? item.periodNo + "限" : "臨時"} ｜ {item.subjectName}</small>
        {roster && <p>{item.reason}</p>}
        {item.version !== item.originalVersion && <p className="notice">申請後に記録が変更されています。現在の内容を確認してください。</p>}
      </div>
      {roster ? <button className="secondary compact" onClick={() => {
        const student = roster.items.find(s => s.attendanceId === item.attendanceId);
        if (student) setSelected({ request: item, student });
      }}>申請を確認</button> :
        <Link href={`/teacher/lessons/${item.lessonId}`}>名簿で確認</Link>}
    </li>)}</ul>
    {selected && <CorrectionDialog request={selected.request} student={selected.student} finalized
      onClose={() => setSelected(null)} onSaved={result => {
        onSaved?.(result);
        setItems(old => old.filter(item => item.requestId !== selected.request.requestId));
        setRevision(v => v + 1);
      }} />}
  </section>;
}
