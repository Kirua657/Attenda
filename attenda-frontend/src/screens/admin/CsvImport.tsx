"use client";
import { useRef, useState } from "react";
import { api, errorMessage } from "@/lib/api";
import styles from "./CsvImport.module.css";
import type { IssuedAccount } from "./IssuedPasswords";

const columns: Record<string, string[]> = {
  students: ["学籍番号", "氏名", "ログインID", "在籍状態"],
  teachers: ["教員コード", "氏名", "ログインID", "初期パスワード"],
  lessons: ["開講授業コード", "教員コード", "実施日", "時限", "開始", "終了", "形態"],
};

// 各データは1行。引用符内のカンマ・二重引用符を許可し、曖昧な列は受け付けない。
function parseLine(line: string, number: number) {
  const fields: string[] = [];
  const pattern = /(?:"((?:[^"]|"")*)"|([^",]*))(,|$)/y;
  while (true) {
    const match = pattern.exec(line);
    if (!match) throw new Error(`${number}行目の引用符を確認してください。`);
    fields.push(match[1]?.replaceAll('""', '"') ?? match[2]);
    if (!match[3]) return fields;
  }
}

export default function CsvImport({ resource, saved }: { resource: string; saved: (message: string, accounts?: IssuedAccount[]) => void }) {
  const headers = columns[resource];
  const accounts = resource !== "lessons";
  // 学生の初期パスワードは自動で作るので、CSVで指定するのは教員だけ
  const passwordColumn = resource === "teachers";
  const fileInput = useRef<HTMLInputElement>(null);
  const [rows, setRows] = useState<string[][]>([]);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const details = useRef<HTMLDetailsElement>(null);
  const template = "data:text/csv;charset=utf-8," + encodeURIComponent("\uFEFF" + headers.join(",") + "\r\n");
  function clear() {
    if (fileInput.current) fileInput.current.value = "";
    setRows([]);
    setError("");
  }
  async function read(file?: File) {
    setRows([]);
    setError("");
    if (!file) return;
    setBusy(true);
    try {
      if (file.size > 512 * 1024) throw new Error("512KB以内のファイルを選択してください。");
      const text = new TextDecoder("utf-8", { fatal: true }).decode(await file.arrayBuffer());
      const lines = text.replace(/[\r\n]+$/, "").split(/\r\n?|\n/);
      if (lines.length < 2 || lines.length > 101) throw new Error("見出しと1〜100件のデータを指定してください。");
      const head = parseLine(lines[0], 1);
      if (head.length !== headers.length || headers.some((h,i) => head[i] !== h))
        throw new Error("見出しが異なります。ひな形の列名と順序を確認してください。");
      const parsed = lines.slice(1).map((line,i) => {
        const cells = parseLine(line, i+2);
        if (cells.length !== headers.length || cells.some(c => !c.trim()))
          throw new Error(`${i+2}行目の列数と空欄を確認してください。`);
        if (passwordColumn && (cells[3].length < 12 || new TextEncoder().encode(cells[3]).length > 72))
          throw new Error(`${i+2}行目の初期パスワードは12文字以上、72バイト以内です。`);
        return cells.map((value,index) => passwordColumn && index === 3 ? value : value.trim());
      });
      setRows(parsed);
    } catch (e) { setError(e instanceof TypeError ? "UTF-8形式のCSVを選択してください。" : errorMessage(e)); }
    finally { setBusy(false); }
  }
  async function submit() {
    setBusy(true);
    setError("");
    try {
      const result = await api<{ added: number; accounts?: IssuedAccount[] }>(`/api/admin/${resource}/import`, { method: "POST", body: rows });
      clear();
      if (details.current) details.current.open = false;
      saved(`${result.added}件を一括登録しました。${result.accounts?.length ? "初期パスワードを控えてください。" : ""}`, result.accounts ?? []);
    } catch (e) { setError(errorMessage(e)); }
    finally { setBusy(false); }
  }
  return <details className={styles.box} ref={details} onToggle={e => { if (!e.currentTarget.open && !busy) clear(); }}>
    <summary>CSVで一括登録</summary>
    <p>UTF-8形式で一度に100件まで。エラーがあると全件取り消します。既存データは上書きしません。</p>
    <p>{resource === "students" ? "初期パスワードは自動で作成し、登録後に一覧で1回だけ表示します（CSVで保存できます）。本人だけに伝えてください。初回ログイン時に変更が必要です。" :
      accounts ? "初期パスワードは個別に設定し、本人だけに伝えてください。初回ログイン時に変更が必要です。登録後は元ファイルを安全に管理してください。" :
      "例：2026-12-08、1、09:15、10:45、NORMAL（対面）またはONLINE（Web）。教室・座席は登録後に設定します。"}</p>
    {resource === "students" && <p>在籍状態は ENROLLED（在籍）、LEAVE（休学）、WITHDRAWN（退学）、GRADUATED（卒業）です。在籍以外の学生は無効なアカウントとして登録されます。</p>}
    <div className={styles.choose}>
      <a href={template} download={`${resource}.csv`}>ひな形をダウンロード</a>
      <input type="file" accept=".csv,text/csv" aria-label="CSVファイル" ref={fileInput} disabled={busy}
        onChange={e => void read(e.target.files?.[0])} />
    </div>
    {error && <p role="alert" className="error">{error}</p>}
    {rows.length > 0 && <>
      <h2>登録前の確認（{rows.length}件）</h2>
      <div className={styles.preview}><table><thead><tr>{headers.map(h => <th key={h}>{h}</th>)}</tr></thead>
        <tbody>{rows.map((row,i) => <tr key={i}>{row.map((value,j) =>
          <td key={j}>{passwordColumn && j === 3 ? "非表示" : value}</td>)}</tr>)}</tbody>
      </table></div>
      <div className="actions">
        <button disabled={busy} onClick={submit}>{busy ? "登録中…" : `${rows.length}件を登録する`}</button>
        <button disabled={busy} className="secondary" onClick={clear}>取り消す</button>
      </div>
    </>}
  </details>;
}
