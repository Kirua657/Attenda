"use client";

import { useEffect, useRef, useState } from "react";
import { teacherApi } from "@/lib/teacher-api";
import { errorMessage } from "@/lib/api";
import { time } from "@/lib/date";
import type { Roster, RosterStudent } from "@/types/attendance";

export default function VerificationDialog({ student, onClose, onSaved, onCorrection }: {
  student: RosterStudent;
  onClose: () => void;
  onSaved: (roster: Roster) => void;
  onCorrection: () => void;
}) {
  const dialog = useRef<HTMLDialogElement>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const reviewed = student.verification?.state === "VERIFIED";
  useEffect(() => { dialog.current?.showModal(); }, []);

  async function submit(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!student.attendanceId) return;
    setBusy(true);
    setError("");
    try {
      const reason = String(new FormData(event.currentTarget).get("reason") ?? "");
      onSaved(await teacherApi.verify(student.attendanceId, reason));
      onClose();
    } catch (e) {
      setError(errorMessage(e));
    } finally {
      setBusy(false);
    }
  }

  return <dialog ref={dialog} aria-labelledby="verification-title" onCancel={event => {
    if (busy) event.preventDefault(); else onClose();
  }}>
    <h2 id="verification-title">{reviewed ? "本人確認の記録" : "出席の本人確認"}</h2>
    <p>{student.studentNo} {student.displayName}</p>
    <p>同じ授業で、このブラウザーから別の学生アカウントでも出席登録がありました。</p>
    {reviewed ? <>
      <p>{student.verification?.reviewerName} ／ {time(student.verification?.reviewedAt ?? null)}</p>
      <p>{student.verification?.reviewReason}</p>
      <button type="button" className="secondary" onClick={onClose}>閉じる</button>
    </> : <form onSubmit={submit}>
      <label>確認の記録<textarea name="reason" rows={3} maxLength={500} required placeholder="例：座席で学生本人に確認" /></label>
      {error && <p role="alert" className="error">{error}</p>}
      <div className="actions">
        <button disabled={busy}>{busy ? "保存中…" : "確認済みにする"}</button>
        <button type="button" className="secondary" onClick={onCorrection} disabled={busy}>出席を訂正</button>
        <button type="button" className="secondary" onClick={onClose} disabled={busy}>戻る</button>
      </div>
    </form>}
  </dialog>;
}
