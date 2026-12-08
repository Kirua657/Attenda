"use client";
import { useEffect, useRef, useState } from "react";
import type { Roster, RosterStudent, StatusCode } from "@/types/attendance";
import { teacherApi } from "@/lib/teacher-api";
import { errorMessage } from "@/lib/api";
import { fromLocal, localInput, time } from "@/lib/date";
export default function CorrectionDialog({ student, onClose, onSaved, finalized }: { finalized: boolean; student: RosterStudent; onClose: () => void; onSaved: (data: Roster) => void }) {
  const dialog = useRef<HTMLDialogElement>(null);
  const earlyAbsence = student.statusCode === "ABSENT" && student.isEarlyLeave;
  const [status, setStatus] = useState<StatusCode>(
    student.statusCode === "PENDING" || !student.statusCode || earlyAbsence ? "PRESENT" : student.statusCode,
  );
  const [early, setEarly] = useState(student.isEarlyLeave);
  const [error, setError] = useState(""), [busy, setBusy] = useState(false);
  useEffect(() => { dialog.current?.showModal(); }, []);
  async function submit(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault(); setBusy(true); setError("");
    const data = new FormData(e.currentTarget), left = String(data.get("leftAt") ?? "");
    try {
      const updated = await teacherApi.correct(student.attendanceId!, { statusCode: status, isLate: status === "PRESENT" && data.has("isLate"), isEarlyLeave: status === "PRESENT" && early, leftAt: status === "PRESENT" && left ? fromLocal(left) : null, remarks: String(data.get("remarks") ?? "").trim() || null, reason: String(data.get("reason")), version: student.version });
      onSaved(updated); onClose();
    } catch (err) { setError(errorMessage(err)); } finally { setBusy(false); }
  }
  return <dialog ref={dialog} onCancel={e => { if (busy) e.preventDefault(); else onClose(); }} aria-labelledby="correction-title"><h2 id="correction-title">出席情報の訂正</h2><p>{student.studentNo} {student.displayName}</p><p className="muted">初回登録時刻 {time(student.registeredAt)} は変更しません。</p>
    {earlyAbsence && <p className="notice">現在は早退による欠課です。退出時刻に基づいて判定します。</p>}
    <form onSubmit={submit}><label>基本区分<select value={status} onChange={e => setStatus(e.target.value as StatusCode)}>{!finalized && <option value="PENDING">{student.registeredAt ? "教員確認中（再登録不可）" : "未登録・未確認"}</option>}<option value="PRESENT">出席</option><option value="ABSENT">欠課</option><option value="APPROVED_ABSENCE">公認欠席</option><option value="SPECIAL_ABSENCE">特別欠席</option></select></label>
      <label className="check"><input name="isLate" type="checkbox" disabled={status !== "PRESENT"} defaultChecked={student.isLate} />遅刻</label>
      <label className="check"><input name="isEarlyLeave" type="checkbox" disabled={status !== "PRESENT"} checked={early} onChange={e => setEarly(e.target.checked)} />早退</label>
      <label>退出時刻（早退時は必須・日本時間）<input name="leftAt" type="datetime-local" step={1} required={status === "PRESENT" && early} disabled={status !== "PRESENT"} defaultValue={student.leftAt ? localInput(new Date(student.leftAt), true) : ""} /></label>
      {status === "PRESENT" && early && <p className="muted">開始から30分未満の退出は欠課、30分以降は遅刻扱いです。遅刻と重なっても1回として数えます。</p>}
      <label>備考<textarea name="remarks" maxLength={2000} rows={2} defaultValue={student.remarks ?? ""} placeholder="本人確認した到着・退出情報など" /></label>
      <label>理由の例<select defaultValue="" onChange={e => {
        const field = e.currentTarget.form?.elements.namedItem("reason");
        if (field instanceof HTMLTextAreaElement && e.target.value) { field.value = e.target.value; field.focus(); }
      }}><option value="">自由入力</option><option>教室で本人の出席を確認</option><option>カメラ不具合のため本人を確認</option><option>公認欠席の申請を確認</option></select></label>
      <label>訂正理由<textarea name="reason" required maxLength={1000} rows={3} /></label>{error && <p role="alert" className="error">{error}</p>}
      <div className="actions"><button disabled={busy}>{busy ? "保存中…" : "理由を記録して保存"}</button><button type="button" className="secondary" disabled={busy} onClick={onClose}>戻る</button></div></form></dialog>;
}
