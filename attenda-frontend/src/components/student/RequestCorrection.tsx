"use client";
import { useState } from "react";
import { api, errorMessage } from "@/lib/api";
import type { HistoryItem } from "@/types/reporting";

export default function RequestCorrection({ row, refresh }: { row: HistoryItem; refresh: () => void }) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  if (!row.attendanceId || row.attendanceState !== "FINALIZED") return null;
  async function submit(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const reason = String(new FormData(event.currentTarget).get("reason")).trim();
    if (!reason) { setError("申請理由を入力してください。"); return; }
    setBusy(true); setError("");
    try {
      await api(`/api/student/attendances/${row.attendanceId}/requests`, {
        method: "POST", body: { version: row.version, reason },
      });
      refresh();
    } catch (e) { setError(errorMessage(e)); }
    finally { setBusy(false); }
  }
  return <div className="request-box">
    {row.requestState && <div className="notice" role="status">
      <strong>{row.requestState === "PENDING" ? "訂正を申請中" : row.requestState === "APPROVED" ? "訂正済み" : "差し戻し"}</strong>
      <p>申請内容　{row.requestReason}</p>
      {row.requestResponse && <p>教員の回答　{row.requestResponse}</p>}
    </div>}
    {row.requestState !== "PENDING" && <details key={row.version}>
      <summary>訂正を申請する</summary>
      <form onSubmit={submit}>
        <label>申請理由<textarea name="reason" rows={3} required maxLength={1000} placeholder="例：当日は出席し、紙の出席簿に記入しました。" /></label>
        <p className="muted">担当教員の確認後に反映されます。不要な個人情報は入力しないでください。</p>
        {error && <p role="alert" className="error">{error}</p>}
        <button disabled={busy}>申請を送信</button>
      </form>
    </details>}
  </div>;
}
