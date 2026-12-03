"use client";
import Link from "next/link";
import { useCallback, useRef, useState } from "react";
import { studentApi } from "@/lib/student-api";
import { ApiError, errorMessage } from "@/lib/api";
import { time, today } from "@/lib/date";
import type { Lesson, Registration } from "@/types/attendance";
import QrScanner from "@/components/student/QrScanner";
import { AttendanceBadge } from "@/components/common/StatusBadge";
import styles from "@/components/student/StudentUi.module.css";

export default function StudentScanPage() {
  const [lesson, setLesson] = useState<Lesson | null>(null);
  const inFlight = useRef(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<{ code: string; message: string } | null>(null);
  const [result, setResult] = useState<Registration | null>(null), [text, setText] = useState("");
  const submit = useCallback(async (token: string) => {
    if (inFlight.current) return;
    inFlight.current = true;
    setBusy(true);
    setError(null);
    setResult(null);
    setLesson(null);
    setText("");
    try {
      const registered = await studentApi.register(token.trim());
      setResult(registered);
      void studentApi.lessons(today()).then(response => {
        setLesson(response.items.find(item => item.lessonId === registered.lessonId) ?? null);
      }).catch(() => {});
    } catch (e) {
      setError({ code: e instanceof ApiError ? e.code : "", message: errorMessage(e) });
    }
    finally { inFlight.current = false; setBusy(false); }
  }, []);
  const alreadyRegistered = error?.code === "ALREADY_REGISTERED";
  const warning = error?.code === "QR_EXPIRED";
  const home = <Link className={`button ${styles.fullAction}`} href="/student">ホームへ戻る</Link>;

  if (result) return <>
    <h1>出席登録</h1>
    <section className={styles.result} role="status">
      <span className={styles.resultMark} aria-hidden="true">✓</span>
      <h2>出席情報を登録しました</h2>
      <div className={styles.card}>
        <AttendanceBadge value={result.statusCode} late={result.isLate} />
        {lesson && <h3>{lesson.subjectName}</h3>}
        <p className={styles.meta}>登録時刻 {time(result.registeredAt)}</p>
      </div>
      {home}
    </section>
  </>;

  if (error) return <>
    <h1>出席登録</h1>
    <section className={`${styles.result} ${alreadyRegistered ? "" : warning ? styles.resultWarning : styles.resultError}`}
      role={alreadyRegistered ? "status" : "alert"}>
      <span className={styles.resultMark} aria-hidden="true">{alreadyRegistered ? "✓" : "!"}</span>
      <h2>{alreadyRegistered ? "既に出席登録済みです" : "出席を登録できませんでした"}</h2>
      <p className={styles.meta}>{error.message}</p>
      {alreadyRegistered ? home :
        <button className={styles.fullAction} onClick={() => setError(null)}>QRコードを再読み取り</button>}
    </section>
  </>;

  return <>
    <h1>QRコードを読み取る</h1>
    {busy ? <p role="status" aria-busy="true">出席を登録しています…</p> :
      <section className={styles.scanPanel}>
        <QrScanner onRead={submit} disabled={false} />
      </section>}
    {!busy && <details className="manual-entry">
      <summary>検証用：QR文字列を入力する</summary>
      <form onSubmit={e => { e.preventDefault(); void submit(text); }}>
        <label>QR文字列<input value={text} onChange={e => setText(e.target.value)}
          autoComplete="off" maxLength={256} required /></label>
        <button>出席を登録</button>
      </form>
    </details>}
  </>;
}
