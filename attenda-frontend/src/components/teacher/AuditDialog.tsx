"use client";
import { useEffect, useRef, useState } from "react";
import { api, errorMessage } from "@/lib/api";
import type { AuditEntry } from "@/types/reporting";
const names: Record<string, string> = { PENDING: "未登録・未確認", PRESENT: "出席", ABSENT: "欠課", APPROVED_ABSENCE: "公認欠席", SPECIAL_ABSENCE: "特別欠席" };
const fields = [["status_code", "基本区分"], ["is_late", "遅刻"], ["is_early_leave", "早退"], ["registered_at", "初回登録時刻"], ["left_at", "退出時刻"], ["remarks", "備考"]];
export default function AuditDialog({ attendanceId, onClose }: { attendanceId: string; onClose: () => void }) {
  const ref = useRef<HTMLDialogElement>(null); const [items, setItems] = useState<AuditEntry[] | null>(null), [error, setError] = useState("");
  useEffect(() => { ref.current?.showModal(); const c = new AbortController(); api<{ items: AuditEntry[] }>(`/api/teacher/attendances/${attendanceId}/history`, { signal: c.signal }).then(r => setItems(r.items)).catch(e => { if (!c.signal.aborted) setError(errorMessage(e)); }); return () => c.abort(); }, [attendanceId]);
  function display(v: string | number | boolean | null | undefined, field: string) { if (v === null || v === undefined) return "—"; if (field === "status_code") return names[String(v)] ?? String(v); if (typeof v === "boolean") return v ? "あり" : "なし"; if (field.endsWith("_at")) return new Date(String(v)).toLocaleString("ja-JP", { timeZone: "Asia/Tokyo" }); return String(v); }
  return <dialog ref={ref} onCancel={onClose} aria-labelledby="audit-title"><h2 id="audit-title">出席の変更履歴</h2>{error && <p className="error" role="alert">{error}</p>}
    {items === null && !error ? <p aria-busy="true">履歴を取得しています…</p> : items?.length === 0 ? <p>変更履歴はありません。</p> : items?.map(h => <section className="panel" key={h.historyId}><strong>{h.changedByName}</strong><p>{new Date(h.changedAt).toLocaleString("ja-JP", { timeZone: "Asia/Tokyo" })}</p><p>理由：{h.reason}</p><div className="table-scroll"><table><thead><tr><th>項目</th><th>変更前</th><th>変更後</th></tr></thead><tbody>{fields.map(([field, label]) => <tr key={field}><th>{label}</th><td>{display(h.beforeValues[field], field)}</td><td>{display(h.afterValues[field], field)}</td></tr>)}</tbody></table></div></section>)}
    <button className="secondary" onClick={onClose}>閉じる</button></dialog>;
}
