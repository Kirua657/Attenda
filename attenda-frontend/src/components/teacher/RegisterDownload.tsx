"use client";
import { useState } from "react";

export default function RegisterDownload({ query, single = false }: { query: string; single?: boolean }) {
  const [message, setMessage] = useState("");
  const [busy, setBusy] = useState(false);
  async function save(format: "csv" | "xlsx" | "register") {
    setBusy(true); setMessage("");
    try {
      const params = new URLSearchParams(query);
      const register = format === "register";
      if (!register) params.set("format", format);
      const response = await fetch(`/api/teacher/attendances/${register ? "register" : "export"}?${params}`, { cache: "no-store" });
      if (response.status === 401) window.dispatchEvent(new Event("attenda:unauthorized"));
      if (!response.ok) throw new Error((await response.json()).message);
      const url = URL.createObjectURL(await response.blob());
      const link = document.createElement("a");
      link.href = url;
      const filename = response.headers.get("X-Register-Name");
      link.download = filename ? decodeURIComponent(filename.replaceAll("+", " ")).replace(/[\\/:*?"<>|]/g, "_") : `出席簿_${params.get("from") || "開始"}_${params.get("until") || "全期間"}.${format}`;
      link.click();
      window.setTimeout(() => URL.revokeObjectURL(url), 30000);
    } catch (e) { setMessage(e instanceof Error && e.message ? e.message : "出席簿を取得できませんでした。"); }
    finally { setBusy(false); }
  }
  if (single) return <div>
    <button type="button" className="secondary compact" disabled={busy} onClick={() => void save("register")}>
      {busy ? "出力中…" : "この授業をExcel出力"}
    </button>
    {message && <p role="alert" className="error">{message}</p>}
  </div>;
  const params = new URLSearchParams(query);
  const individual = params.has("studentId");
  const course = !individual && params.has("courseId");
  return <div className="export-tools">
    <div><strong>検索結果を全ページ出力</strong><small>{individual ? "選択中の学生の履歴だけを出力します。" : course ? "科目別出席簿は授業日・時限ごとに並びます。集計は期間内の確定分のみです。" : "科目を選択して検索すると、科目別出席簿も出力できます。"}</small></div>
    <div className="actions">
      {course && <button type="button" disabled={busy} onClick={() => void save("register")}>科目別出席簿（Excel）</button>}
      <button type="button" className="secondary" disabled={busy} onClick={() => void save("xlsx")}>一覧Excel</button>
      <button type="button" className="secondary" disabled={busy} onClick={() => void save("csv")}>CSV出力</button>
    </div>
    {message && <p role="alert" className="error">{message}</p>}
  </div>;
}
