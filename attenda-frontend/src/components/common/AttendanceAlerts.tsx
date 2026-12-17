"use client";
import Link from "next/link";
import { useEffect, useState } from "react";
import { api, errorMessage } from "@/lib/api";
import css from "./AttendanceAlerts.module.css";

export type AttendanceAlert = {
  courseId: string; courseCode: string; subjectName: string; className: string;
  studentId: string; studentNo: string; displayName: string;
  absenceLimit: number; convertedAbsentCount: number; remainingAbsences: number; shortage: boolean;
  currentRate: number | null; forecastState: string;
};

function remaining(alert: AttendanceAlert) {
  return alert.shortage ? `${-alert.remainingAbsences}時限不足` : alert.remainingAbsences === 0 ? "あと1回で不足" : `あと${alert.remainingAbsences + 1}回で不足`;
}

/**
 * 要注意の学生（あと2回以内の欠課で出席不足になる、またはすでに不足）。
 * 教員は担当授業、管理者は全授業、学生は自分の履修授業。過去の授業に未確定がある場合は確定済みの記録で計算する。
 */
export default function AttendanceAlerts({ scope }: { scope: "teacher" | "student" }) {
  const [items, setItems] = useState<AttendanceAlert[] | null>(null), [error, setError] = useState("");
  useEffect(() => {
    const controller = new AbortController();
    api<{ items: AttendanceAlert[] }>(`/api/${scope}/attendance-alerts`, { signal: controller.signal })
      .then(result => setItems(result.items))
      .catch(e => { if (!controller.signal.aborted) setError(errorMessage(e)); });
    return () => controller.abort();
  }, [scope]);

  if (scope === "student") {
    if (!items?.length) return null;
    return <section className={css.student} role="status" aria-label="出席の注意">
      {items.map(a => <p key={a.courseId}>
        <strong>{a.subjectName}</strong>　{a.shortage ? "出席が不足しています。担当の先生に相談してください。"
          : a.remainingAbsences === 0 ? "あと1回欠課すると出席不足になります。" : `あと${a.remainingAbsences + 1}回欠課すると出席不足になります。`}
        <Link href={`/student/courses/${a.courseId}`}>集計を見る</Link>
      </p>)}
    </section>;
  }

  return <section className="panel" aria-labelledby="alert-title">
    <h2 id="alert-title">要注意の学生{items && items.length > 0 && <span className={css.count}>{items.length}件</span>}</h2>
    <p className="muted">あと2回以内の欠課（遅刻・早退の換算を含む）で出席不足になる学生と、すでに不足している学生です。確定済みの出席で計算しています。</p>
    {error && <p role="alert" className="error">{error}</p>}
    {!items ? !error && <p aria-busy="true">集計しています…</p> : items.length === 0 ? <p>該当する学生はいません。</p> :
      <div className="table-scroll"><table>
        <thead><tr><th>状況</th><th>学籍番号</th><th>氏名</th><th>授業</th><th>欠課（換算）／上限</th><th>出席率</th></tr></thead>
        <tbody>{items.map(a => <tr key={a.courseId + ":" + a.studentId} className={a.shortage ? css.shortage : undefined}>
          <td><span className={a.shortage ? css.badgeShortage : css.badge}>{remaining(a)}</span></td>
          <td>{a.studentNo}</td><td><strong>{a.displayName}</strong></td>
          <td>{a.subjectName}<span className="muted">　{a.className}・{a.courseCode}</span></td>
          <td>{a.convertedAbsentCount} ／ {a.absenceLimit}</td>
          <td>{a.currentRate == null ? "—" : `${a.currentRate.toFixed(1)}%`}</td>
        </tr>)}</tbody>
      </table></div>}
  </section>;
}
