"use client";
import { useState } from "react";

export default function RegisterDownload({ query }: { query: string }) {
  const [message, setMessage] = useState("");
  const [busy, setBusy] = useState(false);
  async function save(format: "csv" | "xlsx") {
    setBusy(true); setMessage("");
    try {
      const params = new URLSearchParams(query);
      params.set("format", format);
      const response = await fetch(`/api/teacher/attendances/export?${params}`, { cache: "no-store" });
      if (response.status === 401) window.dispatchEvent(new Event("attenda:unauthorized"));
      if (!response.ok) throw new Error((await response.json()).message);
      const url = URL.createObjectURL(await response.blob());
      const link = document.createElement("a");
      link.href = url;
      link.download = `出席簿_${params.get("from") || "開始"}_${params.get("until") || "全期間"}.${format}`;
      link.click();
      window.setTimeout(() => URL.revokeObjectURL(url), 30000);
    } catch (e) { setMessage(e instanceof Error && e.message ? e.message : "出席簿を取得できませんでした。"); }
    finally { setBusy(false); }
  }
  return <div className="export-tools">
    <div><strong>検索結果を全ページ出力</strong><small>学籍番号の先頭のゼロを保つにはExcelを選択してください。</small></div>
    <div className="actions">
      <button type="button" disabled={busy} onClick={() => void save("xlsx")}>Excel出力</button>
      <button type="button" className="secondary" disabled={busy} onClick={() => void save("csv")}>CSV出力</button>
    </div>
    {message && <p role="alert" className="error">{message}</p>}
  </div>;
}
