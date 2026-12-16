"use client";
import { useEffect, useRef, useState } from "react";
import { api, errorMessage } from "@/lib/api";
import { today } from "@/lib/date";
import type { Lesson } from "@/screens/admin/monthly-types";
import styles from "./Month.module.css";

const periods = [1, 2, 3, 4];
const kind = (item: Lesson) => item.cancelled ? "休講" : item.isMakeup ? "補講" : "";

export default function StudentMonth() {
  const [current] = useState(today);
  const [month, setMonth] = useState(current.slice(0, 7));
  const [rows, setRows] = useState<Lesson[]>();
  const [error, setError] = useState("");
  const [selected, setSelected] = useState<Lesson>();
  const dialog = useRef<HTMLDialogElement>(null);

  useEffect(() => {
    const c = new AbortController();
    api<Lesson[]>("/api/student/monthly?month=" + month, { signal: c.signal })
      .then(items => { if (!c.signal.aborted) setRows(items); })
      .catch(e => { if (!c.signal.aborted) setError(errorMessage(e)); });
    return () => c.abort();
  }, [month]);

  function change(value: string) {
    if (value === month || !/^\d{4}-(0[1-9]|1[012])$/.test(value)) return;
    setRows(undefined);
    setError("");
    setMonth(value);
  }
  const [year, number] = month.split("-").map(Number);
  const shift = (step: number) => change(new Date(Date.UTC(year, number - 1 + step, 1)).toISOString().slice(0, 7));
  const days = new Date(year, number, 0).getDate();
  const courses = [...new Set(rows?.map(item => item.courseId))].sort();

  function cell(item: Lesson) {
    return <button key={item.lessonId} data-tone={courses.indexOf(item.courseId) % 5}
      data-kind={kind(item)} onClick={() => { setSelected(item); dialog.current?.showModal(); }}>
      {kind(item) && <b>{kind(item)}</b>}
      <span>{item.subjectName}</span>
    </button>;
  }

  return <div className={styles.month}>
    <div className={styles.title}>
      <h1>月間時間割</h1>
      <button onClick={() => change(current.slice(0, 7))}>今月</button>
    </div>
    <div className={styles.controls}>
      <button aria-label="前月" onClick={() => shift(-1)}>‹</button>
      <input type="month" aria-label="表示月" value={month} onChange={event => change(event.target.value)} />
      <button aria-label="翌月" onClick={() => shift(1)}>›</button>
    </div>
    {error ? <p role="alert">{error}</p> : !rows ? <p>読み込み中…</p> : !rows.length ?
      <p>公開された授業はありません。</p> :
      <table aria-label={month + " 月間時間割"}>
        <thead><tr><th scope="col">日付</th>{periods.map(p => <th scope="col" key={p}>{p}限</th>)}</tr></thead>
        {Array.from({ length: days }, (_, i) => {
          const date = month + "-" + String(i + 1).padStart(2, "0");
          const weekday = new Date(year, number - 1, i + 1).getDay();
          const daily = rows.filter(r => r.date === date);
          const extra = daily.filter(r => r.period == null || !periods.includes(r.period));
          return <tbody key={date} data-weekday={weekday} aria-current={date === current ? "date" : undefined}>
            <tr>
              <th scope="rowgroup" rowSpan={extra.length ? 2 : 1}>{i + 1} <small>{"日月火水木金土"[weekday]}</small></th>
              {daily.length ? periods.map(p =>
                <td key={p}>{daily.filter(r => r.period === p).map(cell)}</td>
              ) : <td colSpan={4}>—</td>}
            </tr>
            {!!extra.length && <tr><td colSpan={4}>臨時・その他{extra.map(cell)}</td></tr>}
          </tbody>;
        })}
      </table>}
    <dialog ref={dialog} aria-labelledby="lesson-name">
      {selected && <>
        <p>{selected.date.replaceAll("-", "/")}　{selected.period ? selected.period + "限" : "臨時"}　{kind(selected)}</p>
        <h2 id="lesson-name">{selected.subjectName}</h2>
        <p>{selected.start}〜{selected.finish}　{selected.online ? "Web" : selected.room ?? "教室未定"}</p>
        <p>担当　{selected.teacher}</p>
      </>}
      <button onClick={() => dialog.current?.close()}>閉じる</button>
    </dialog>
  </div>;
}
