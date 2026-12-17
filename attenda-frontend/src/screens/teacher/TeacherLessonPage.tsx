"use client";
import { useLessonClock } from "./useLessonClock";
import { useAuth } from "@/components/common/AuthProvider";
import RegisterDownload from "@/components/teacher/RegisterDownload";
import Link from "next/link";
import { useEffect, useRef, useState } from "react";
import type { OpenInput, Qr, Roster, RosterStudent } from "@/types/attendance";
import { teacherApi } from "@/lib/teacher-api";
import { ApiError, errorMessage } from "@/lib/api";
import { fromLocal, localInput, time, today } from "@/lib/date";
import { AttendanceBadge, StateBadge } from "@/components/common/StatusBadge";
import QrDisplay from "@/components/teacher/QrDisplay";
import CorrectionDialog from "@/components/teacher/CorrectionDialog";
import SeatBoard from "@/components/teacher/SeatBoard";
import TeacherSeatPanel from "@/components/teacher/TeacherSeatPanel";
import RequestInbox from "@/components/teacher/RequestInbox";
import AuditDialog from "@/components/teacher/AuditDialog";
import VerificationDialog from "@/components/teacher/VerificationDialog";
import styles from "./TeacherUi.module.css";

function isPending(student: RosterStudent) {
  return student.statusCode === null || student.statusCode === "PENDING";
}

function CheckCount({ label, count, action, onClick, ariaLabel }: {
  label: string; count: number; action: string; onClick: () => void; ariaLabel: string;
}) {
  return <div className={`${styles.phaseCount} ${count > 0 ? styles.countAttention : ""}`}>
    <dt>{label}</dt>
    <dd><strong>{count}</strong><span>人</span></dd>
    {count > 0 && <dd>
      <button className="secondary compact" type="button" onClick={onClick}
        aria-controls="attendance-roster" aria-label={ariaLabel}>{action}</button>
    </dd>}
  </div>;
}

export default function TeacherLessonPage({ lessonId }: { lessonId: string }) {
  const { user } = useAuth();
  const canReceive = user?.role === "TEACHER";
  const [data, setData] = useState<Roster | null>(null), [qr, setQr] = useState<Qr | null>(null);
  const now = useLessonClock();
  const [error, setError] = useState(""), [busy, setBusy] = useState(false), [retry, setRetry] = useState(0);
  const closeDialog = useRef<HTMLDialogElement>(null);
  const [confirming, setConfirming] = useState(""), [selected, setSelected] = useState<RosterStudent | null>(null);
  const [filter, setFilter] = useState(""), [view, setView] = useState("roster"), [audit, setAudit] = useState<string | null>(null);
  const [rosterFilter, setRosterFilter] = useState<"all" | "pending" | "review">("all");
  const [verification, setVerification] = useState<RosterStudent | null>(null);
  const [qrError, setQrError] = useState("");
  const rosterHeading = useRef<HTMLHeadingElement>(null);
  const state = data?.lesson.attendanceState;
  useEffect(() => {
    const ctrl = new AbortController();
    teacherApi.roster(lessonId, ctrl.signal).then(r => { setData(r); setError(""); }).catch(e => { if (!ctrl.signal.aborted) setError(errorMessage(e)); });
    return () => ctrl.abort();
  }, [lessonId, retry]);
  useEffect(() => {
    if (!(state === "OPEN" || state === "CLOSED") || busy || selected || verification) return;
    const ctrl = new AbortController(); let inFlight = false;
    const timer = setInterval(async () => {
      if (document.hidden || inFlight) return;
      inFlight = true;
      try { const r = await teacherApi.roster(lessonId, ctrl.signal); if (!ctrl.signal.aborted) { setData(r); setError(""); } }
      catch (e) { if (!ctrl.signal.aborted) setError(errorMessage(e)); }
      finally { inFlight = false; }
    }, 3000);
    return () => { clearInterval(timer); ctrl.abort(); };
  }, [state, lessonId, busy, selected, verification]);
  useEffect(() => {
    if (!canReceive || state !== "OPEN" || busy) return;
    const ctrl = new AbortController();
    let timer: ReturnType<typeof setTimeout>;
    async function refresh() {
      if (ctrl.signal.aborted) return;
      if (document.hidden) {
        timer = setTimeout(refresh, 1000);
        return;
      }
      try {
        const next = await teacherApi.currentQr(lessonId, ctrl.signal);
        if (!ctrl.signal.aborted) {
          setQr(next);
          setQrError("");
        }
      } catch (e) {
        if (ctrl.signal.aborted) return;
        if (e instanceof ApiError && e.code === "ATTENDANCE_CLOSED") {
          setQrError(e.message);
          return;
        }
        setQrError("QRを更新できません。再試行しています。");
        timer = setTimeout(refresh, 1500);
      }
    }
    timer = setTimeout(refresh, qr ? Math.max(250, qr.refreshAfterMs) : 0);
    return () => { clearTimeout(timer); ctrl.abort(); };
  }, [canReceive, state, busy, lessonId, qr]);
  async function open(input: OpenInput) {
    setBusy(true); setError(""); setQrError("");
    try { const q = await teacherApi.open(lessonId, input); setQr(q); setData(await teacherApi.roster(lessonId)); }
    catch (e) { setError(errorMessage(e)); } finally { setBusy(false); }
  }
  async function change(action: "close" | "finalize") {
    setBusy(true); setError("");
    try {
      setData(action === "close" ? await teacherApi.close(lessonId) : await teacherApi.finalize(lessonId, confirming));
      setQr(null);
      setConfirming("");
      if (action === "finalize" && rosterFilter === "pending") setRosterFilter("all");
    }
    catch (e) { setError(errorMessage(e)); } finally { setBusy(false); }
  }
  async function recordPast(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const reason = String(new FormData(event.currentTarget).get("reason"));
    setBusy(true); setError("");
    try { setData(await teacherApi.recordPast(lessonId, reason)); }
    catch (e) { setError(errorMessage(e)); } finally { setBusy(false); }
  }
  function start(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault(); const f = new FormData(e.currentTarget);
    void open({ expiresInSeconds: 20, attendanceBaseAt: fromLocal(String(f.get("base"))), lateAfterAt: fromLocal(String(f.get("late"))),
      absentAfterAt: f.get("absent") ? fromLocal(String(f.get("absent"))) : null,
      reason: String(f.get("reason")) });
  }
  if (!data) return <><Link href="/teacher">担当授業へ戻る</Link>{error ? <p className="error" role="alert">{error}</p> : <p aria-busy="true">名簿を読み込んでいます…</p>}<button className="secondary" onClick={() => setRetry(v => v + 1)}>再取得</button></>;
  const { lesson, items } = data;
  const scheduledStart = new Date(lesson.startsAt);
  const defaultLate = new Date(Math.min(scheduledStart.getTime() + 5 * 60_000, Date.parse(lesson.endsAt) - 1000));
  const pendingStudents = items.filter(isPending);
  const pending = pendingStudents.length;
  const checking = items.filter(s => s.verification?.state === "NOT_CHECKED").length;
  const ended = Date.parse(lesson.endsAt) <= now;
  const cancelled = lesson.executionStatus === "CANCELLED";
  const recorded = items.length - pending;
  const needsReview = items.filter(student => student.verification?.state === "REVIEW_REQUIRED").length;
  const pendingOnly = rosterFilter === "pending";
  const reviewOnly = rosterFilter === "review";
  const shown = items.filter(student =>
    (!pendingOnly || isPending(student)) &&
    (!reviewOnly || student.verification?.state === "REVIEW_REQUIRED") &&
    `${student.studentNo} ${student.displayName}`.includes(filter));
  const counts = [
    ["出席（遅刻・早退含む）", items.filter(student => student.statusCode === "PRESENT").length],
    ["欠課", items.filter(student => student.statusCode === "ABSENT").length],
    ["公認欠席", items.filter(student => student.statusCode === "APPROVED_ABSENCE").length],
    ["特別欠席", items.filter(student => student.statusCode === "SPECIAL_ABSENCE").length],
  ] as const;
  function showRoster(kind: typeof rosterFilter) {
    setView("roster");
    setFilter("");
    setRosterFilter(kind);
    setConfirming("");
    rosterHeading.current?.focus();
  }
  return <>
    <Link className="back-link" href="/teacher">担当授業へ戻る</Link>
    <header className={styles.lessonHeading}>
      <div>
        <h1>{lesson.subjectName}</h1>
        <p className="muted">{lesson.lessonDate}　{lesson.periodNo ? lesson.periodNo+"限" : "臨時"}　{time(lesson.startsAt).slice(0,5)}〜{time(lesson.endsAt).slice(0,5)}　／　{lesson.className}{lesson.classroomName && "　"+lesson.classroomName}</p>
      </div>
      {cancelled ? <span className="badge">休講</span> : <StateBadge value={lesson.attendanceState} />}
    </header>
    {error && <p role="alert" className="error">{error}</p>}
    {cancelled && <p className="notice">休講のため、出席受付は行いません。</p>}
    {!cancelled && state === "NOT_STARTED" && lesson.lessonDate > today() && <p className="notice">受付は授業当日から開始できます。</p>}
    {canReceive && !cancelled && state === "NOT_STARTED" && ended && <section className={`panel ${styles.startPanel}`}>
      <h2>授業終了後の出席入力</h2>
      <p>QR受付は終了しています。出席簿などの記録をもとに、学生ごとに入力してから確定します。</p>
      <form onSubmit={recordPast}>
        <label>事後入力の理由<input name="reason" required maxLength={240} placeholder="例：通信障害のため紙の出席簿で確認" /></label>
        <button disabled={busy}>事後入力用の名簿を作成</button>
      </form>
    </section>}
    {canReceive && !cancelled && state === "NOT_STARTED" && !ended && lesson.lessonDate <= today() && <section className={`panel ${styles.startPanel}`}>
      <h2>出席受付</h2>
      <p className="muted">時刻は日本時間です。開始後は判定時刻が固定されます。</p>
      <form onSubmit={start}>
        <div className="form-grid">
          <label>授業開始の基準時刻<input type="datetime-local" name="base" step={1} defaultValue={localInput(scheduledStart, true)} required /></label>
          <label>遅刻になる時刻<input type="datetime-local" name="late" step={1} defaultValue={localInput(defaultLate, true)} required /></label>
        </div>
        <details className="reception-options" onInvalidCapture={e => { e.currentTarget.open = true; }}>
          <summary>欠課になる時刻と設定理由</summary>
            <label>欠課になる時刻（任意）<input type="datetime-local" name="absent" /></label>
          <label>基準の設定理由<input name="reason" required maxLength={255} defaultValue="受付開始時に基準を確認" /></label>
        </details>
        <button disabled={busy}>基準を確定して受付開始</button>
      </form>
    </section>}
    {state === "OPEN" && needsReview > 0 && <p className="notice" role="status">
      同じブラウザーで複数の登録がありました。<button className="secondary compact" onClick={() => showRoster("review")}>本人確認待ち {needsReview}人を見る</button>
    </p>}
    {canReceive && state === "OPEN" && <section className={`panel ${styles.phasePanel}`} aria-labelledby="reception-heading">
      <div className={styles.receptionHeader}>
        <h2 id="reception-heading">出席受付中</h2>
        <button onClick={() => closeDialog.current?.showModal()} disabled={busy}>受付を終了</button>
        <dialog ref={closeDialog} aria-labelledby="close-title">
          <h2 id="close-title">QR受付を終了しますか？</h2>
          <p className="notice">未登録・未確認は <strong>{pending}人</strong> です。</p>
          <p>終了するとQR受付は再開できません。確定までは名簿から手入力できます。</p>
          <div className="actions">
            <button className="secondary" onClick={() => closeDialog.current?.close()}>受付を続ける</button>
            <button className="faculty-danger" disabled={busy} onClick={() => { closeDialog.current?.close(); void change("close"); }}>受付を終了する</button>
          </div>
        </dialog>
      </div>
      <dl className={styles.phaseCounts}>
        <div className={styles.phaseCount}>
          <dt>記録済み</dt>
          <dd><strong>{recorded}</strong><span> / {items.length}人</span></dd>
          <dd>出席 {items.filter(s => s.statusCode === "PRESENT").length}人（うち遅刻 {items.filter(s => s.statusCode === "PRESENT" && s.isLate).length}人）</dd>
          <dd><progress value={recorded} max={items.length || 1} aria-label="出席の記録進捗" /></dd>
        </div>
        <CheckCount label="未登録・未確認" count={pending} action="未登録者を見る"
          onClick={() => showRoster("pending")} ariaLabel={`未登録・未確認の${pending}人を表示`} />
      </dl>
    </section>}
    {canReceive && state === "CLOSED" && <section className={`panel ${styles.phasePanel}`} aria-labelledby="finalize-heading">
      <h2 id="finalize-heading">出席確定前の確認</h2>
      <dl className={styles.phaseCounts}>
        <CheckCount label="未登録・未確認" count={pending} action="未登録者を見る"
          onClick={() => showRoster("pending")} ariaLabel={`未登録・未確認の${pending}人を表示`} />
        <CheckCount label="本人確認待ち" count={needsReview} action="本人確認待ちを見る"
          onClick={() => showRoster("review")} ariaLabel={`本人確認待ちの${needsReview}人を表示`} />
      </dl>
      {checking > 0 && <p role="status">本人確認の検査中です（残り{checking}人）。完了後に確定できます。</p>}
      {confirming && confirming !== data.revision && <p className="notice" role="alert">名簿が更新されました。変更内容を確認してから再度進んでください。</p>}
      {confirming && confirming === data.revision ? <div className="confirmation">
        <p>{pending > 0 ? `未登録・未確認の${pending}人を欠課として確定します。` : "現在の名簿で出席を確定します。"}</p>
        {pending > 0 && <ul>{pendingStudents.map(s => <li key={s.studentId}>{s.studentNo}　{s.displayName}</li>)}</ul>}
        {needsReview > 0 && <p>本人確認待ちの{needsReview}人は、確定後も名簿から確認できます。</p>}
        <div className="actions">
          <button className={pending > 0 ? "faculty-danger" : undefined} disabled={busy || checking > 0} onClick={() => void change("finalize")}>
            {pending > 0 ? "未登録者を欠課として確定する" : "出席を確定する"}</button>
          <button className="secondary" disabled={busy} onClick={() => setConfirming("")}>戻る</button>
        </div>
      </div> : <button disabled={busy || checking > 0} onClick={() => setConfirming(data.revision)}>出席確定へ進む</button>}
    </section>}
    {state === "FINALIZED" && <RequestInbox roster={data} onSaved={setData} />}
    {state === "FINALIZED" && <dl className={styles.finalSummary} aria-label="確定済みの出席状況">
      {counts.map(([label, count]) => <div key={label}><dt>{label}</dt><dd>{count}<small>人</small></dd></div>)}
    </dl>}
    <div className={`${styles.workbench} ${state === "OPEN" ? styles.receiving : ""}`}>

    {canReceive && state === "OPEN" && <section className={`panel ${styles.qrPanel}`}>
      <h2>受付用QRコード</h2>
      {qr ? <QrDisplay key={qr.qrPayload} qr={qr} /> : <p className="muted">QRを準備しています…</p>}
      {qrError && <p role="status">{qrError}</p>}
      <div className="actions">
        <a className="button" href={`/teacher-projection/${encodeURIComponent(lessonId)}`}
          target="_blank" rel="noopener noreferrer" onClick={event => {
            if (event.ctrlKey || event.metaKey || event.altKey || event.shiftKey) return;
            const popup = window.open("", "_blank", "popup,width=900,height=820");
            if (!popup) return;
            event.preventDefault();
            popup.opener = null;
            popup.location.replace(event.currentTarget.href);
          }}>QRを大きく表示</a>
        <button className="secondary" onClick={() => void open({ expiresInSeconds: 20 })} disabled={busy}>QRを再発行</button>
      </div>
    </section>}
    <section className={`panel ${styles.roster}`} id="attendance-roster" aria-labelledby="attendance-roster-heading">
      <div className="section-heading">
        <h2 id="attendance-roster-heading" ref={rosterHeading} tabIndex={-1}>出席名簿 <span className="muted">{items.length}人</span></h2>
        <div className="actions">
          {items.length > 0 && !busy && <RegisterDownload single query={`lessonId=${lesson.lessonId}`} />}
          <button className="secondary compact" disabled={busy} onClick={() => setRetry(v => v + 1)}>名簿を更新</button>
        </div>
      </div>
      <div className={styles.viewBar}>
      <div className="faculty-tabs" role="group" aria-label="名簿の表示">
        <button aria-pressed={view === "roster" && rosterFilter==="all"} onClick={() => { setRosterFilter("all"); setView("roster"); }}>出席番号順一覧</button>
        <button aria-pressed={view === "seats"} onClick={() => setView("seats")}>座席表</button>
        {!cancelled && <button aria-pressed={view === "seatEdit"}
          onClick={() => setView("seatEdit")}>{state === "NOT_STARTED" ? "座席を割り当てる" : "席の移動"}</button>}
        {pending>0 && state!=="NOT_STARTED" && <button aria-pressed={pendingOnly && view==="roster"}
          onClick={()=>showRoster(pendingOnly && view==="roster"?"all":"pending")}>未登録・未確認 {pending}人</button>}
        {needsReview > 0 && <button className="secondary compact" aria-pressed={reviewOnly && view === "roster"}
          onClick={() => showRoster("review")}>要確認 {needsReview}人</button>}
      </div>
      {view==="roster" && <input type="search" aria-label="氏名・学籍番号で絞込み" placeholder="氏名・学籍番号で検索" value={filter} onChange={e=>setFilter(e.target.value)}/>}
      </div>
      {view === "roster" && <div>
        {(pendingOnly || reviewOnly) && <div className={styles.filterNotice}>
          <strong>{reviewOnly ? "本人確認が必要な学生のみ" : "未登録・未確認のみ"}</strong>
          <button className="secondary compact" onClick={() => showRoster("all")}>全員を表示</button>
        </div>}

        {(filter || pendingOnly || reviewOnly) && <p>一覧の表示 {shown.length}人 / 全体 {items.length}人</p>}
      </div>}
      {view === "seatEdit" ? <TeacherSeatPanel lessonId={lesson.lessonId} onMoved={() => setRetry(v => v + 1)} /> :
        view === "seats" ? <SeatBoard roster={data} onSelect={student => {
        if (student.verification?.state === "REVIEW_REQUIRED") setVerification(student);
        else setSelected(student);
      }} disabled={busy} /> :
        <div className="table-scroll">
          <table>
            <thead><tr><th>出席番号</th><th>学籍番号</th><th>氏名</th><th>出席状態</th><th>初回登録時刻</th><th>備考</th><th>操作</th></tr></thead>
            <tbody>{shown.map(student => <tr key={student.studentId}>
              <td>{student.attendanceNo ?? "—"}</td>
              <td>{student.studentNo}</td>
              <td><strong>{student.displayName}</strong></td>
              <td>{student.registeredAt && isPending(student) ? <span className="badge">教員確認中</span> :
                <AttendanceBadge value={student.statusCode} late={student.isLate} early={student.isEarlyLeave} />}</td>
              <td>{time(student.registeredAt)}</td>
              <td style={{ whiteSpace: "normal", minWidth: 100 }}>{student.remarks ?? "—"}</td>
              <td>{student.attendanceId && <div className={styles.tableActions}>
                {student.verification?.state === "REVIEW_REQUIRED" && <button className="secondary compact"
                  disabled={busy} onClick={() => setVerification(student)}>要確認</button>}
                {student.verification?.state === "VERIFIED" && <button className="secondary compact"
                  onClick={() => setVerification(student)}>本人確認の記録</button>}
                {student.verification?.state === "NOT_CHECKED" && <span className="muted">未検査</span>}
                {student.verification?.state === "UNAVAILABLE" && <span className="muted">判定材料なし</span>}
                <button className="secondary compact" disabled={busy} onClick={() => setSelected(student)}>訂正</button>
                <button className="secondary compact" onClick={() => setAudit(student.attendanceId)}>変更履歴</button>
              </div>}</td>
            </tr>)}</tbody>
          </table>
          {shown.length === 0 && <p>{filter ? "表示する学生がいません。" : pendingOnly
            ? "未登録・未確認の学生はいません。" : reviewOnly ? "本人確認待ちの学生はいません。" : "表示する学生がいません。"}</p>}
        </div>}
    </section>
    </div>
    {state !== "NOT_STARTED" && <details className="panel">
      <summary>開始時に確定した基準（参照のみ）</summary>
      <p>出席の基準 {time(lesson.attendanceBaseAt)} / 遅刻 {time(lesson.lateAfterAt)} / 欠課 {time(lesson.absentAfterAt)}</p>
      <p>早退は開始の基準から30分未満で欠課、それ以降は遅刻扱いです。</p>
      <p>設定理由：{lesson.attendanceRuleNote ?? "—"}</p>
      <p className="muted">設定者 {lesson.ruleSetByName ?? "—"} / {lesson.attendanceRuleSetAt ? new Date(lesson.attendanceRuleSetAt).toLocaleString("ja-JP", { timeZone: "Asia/Tokyo" }) : "—"}</p>
    </details>}
    {selected && <CorrectionDialog finalized={state === "FINALIZED"} student={selected} onClose={() => setSelected(null)} onSaved={setData} />}
    {audit && <AuditDialog key={audit} attendanceId={audit} onClose={() => setAudit(null)} />}
    {verification && <VerificationDialog student={verification} onClose={() => setVerification(null)}
      onSaved={setData} onCorrection={() => { setSelected(verification); setVerification(null); }} />}
  </>;
}
