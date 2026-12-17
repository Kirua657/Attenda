"use client";
import { useEffect, useRef, useState } from "react";
import type { Roster, RosterStudent, StatusCode } from "@/types/attendance";
import { teacherApi } from "@/lib/teacher-api";
import { requestLabels, type ReviewRequest } from "@/types/reporting";
import { api, errorMessage } from "@/lib/api";
import { fromLocal, localInput } from "@/lib/date";
export default function CorrectionDialog({ student, onClose, onSaved, finalized, request }: { request?: ReviewRequest; finalized: boolean; student: RosterStudent; onClose: () => void; onSaved: (data: Roster) => void }) {
  const dialog = useRef<HTMLDialogElement>(null);
  const earlyAbsence = student.statusCode === "ABSENT" && student.isEarlyLeave;
  // 特別欠席は廃止。すでに特別欠席の記録だけ、その区分を選択肢に残す。以前の特別欠席の申請は差し戻しのみ
  const keepSpecial = student.statusCode === "SPECIAL_ABSENCE";
  const specialRequest = request?.requestKind === "SPECIAL_ABSENCE";
  const [status, setStatus] = useState<StatusCode>(
    request?.requestKind === "APPROVED_ABSENCE" ? request.requestKind :
      student.statusCode === "PENDING" || !student.statusCode || earlyAbsence ? "PRESENT" : student.statusCode,
  );
  const [returning, setReturning] = useState(specialRequest);
  // 退出時刻は分まで入力する。変更しなかった場合は元の時刻（秒を含む）をそのまま送る
  const originalLeft = student.leftAt ? localInput(new Date(student.leftAt)) : "";
  const [early, setEarly] = useState(student.isEarlyLeave);
  const [error, setError] = useState(""), [busy, setBusy] = useState(false);
  useEffect(() => { dialog.current?.showModal(); }, []);
  async function submit(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault(); setBusy(true); setError("");
    const data = new FormData(e.currentTarget), left = String(data.get("leftAt") ?? "");
    try {
      const correction = { statusCode: status, isLate: status === "PRESENT" && data.has("isLate"), isEarlyLeave: status === "PRESENT" && early, leftAt: status === "PRESENT" && left ? (left === originalLeft && student.leftAt ? student.leftAt : fromLocal(left)) : null, remarks: String(data.get("remarks") ?? "").trim() || null, reason: String(data.get("reason")), version: student.version };
      const updated = request
        ? await api<Roster>(`/api/teacher/correction-requests/${request.requestId}/resolve`, {
            method: "POST",
            body: { ...(returning ? { version: student.version } : {
              statusCode: correction.statusCode, isLate: correction.isLate, isEarlyLeave: correction.isEarlyLeave,
              leftAt: correction.leftAt, remarks: correction.remarks, version: student.version,
            }), decision: returning ? "RETURNED" : "APPROVED", response: correction.reason },
          })
        : await teacherApi.correct(student.attendanceId!, correction);
      onSaved(updated); onClose();
    } catch (err) { setError(errorMessage(err)); } finally { setBusy(false); }
  }
  return <dialog ref={dialog} onCancel={e => { if (busy) e.preventDefault(); else onClose(); }} aria-labelledby="correction-title"><h2 id="correction-title">出席情報の訂正</h2><p>{student.studentNo} {student.displayName}</p><p className="muted">{student.registeredAt
      ? "初回登録時刻 " + localInput(new Date(student.registeredAt), true).replace("T", " ") + " は変更しません。"
      : "初めて出席として保存すると、操作した時刻を初回登録時刻として記録します。"}</p>
    {earlyAbsence && <p className="notice">現在は早退による欠課です。退出時刻に基づいて判定します。</p>}
    {request && <div className="notice"><strong>{requestLabels[request.requestKind]}の申請</strong><p>{request.reason}</p>
      {specialRequest ? <p>特別欠席は廃止したため、この申請は差し戻してください。</p> :
      <label>対応<select value={returning ? "return" : "approve"} onChange={e => setReturning(e.target.value === "return")}>
        <option value="approve">記録を訂正して承認</option><option value="return">記録を変えずに差し戻す</option>
      </select></label>}</div>}
    <form onSubmit={submit}>{!returning && <><label>基本区分<select value={status} onChange={e => setStatus(e.target.value as StatusCode)}>{!finalized && <option value="PENDING">{student.registeredAt ? "教員確認中（再登録不可）" : "未登録・未確認"}</option>}<option value="PRESENT">出席</option><option value="ABSENT">欠課</option><option value="APPROVED_ABSENCE">公認欠席</option>{keepSpecial && <option value="SPECIAL_ABSENCE">特別欠席（以前の記録）</option>}</select></label>
      <label className="check"><input name="isLate" type="checkbox" disabled={status !== "PRESENT"} defaultChecked={student.isLate} />遅刻</label>
      <label className="check"><input name="isEarlyLeave" type="checkbox" disabled={status !== "PRESENT"} checked={early} onChange={e => setEarly(e.target.checked)} />早退</label>
      <label>退出時刻（早退時は必須・日本時間）<input name="leftAt" type="datetime-local" step={60} required={status === "PRESENT" && early} disabled={status !== "PRESENT"} defaultValue={originalLeft} /></label>
      {status === "PRESENT" && early && <p className="muted">開始から30分未満の退出は欠課、30分以降は遅刻扱いです。遅刻と重なっても1回として数えます。</p>}
      <label>備考（学生にも表示）<textarea name="remarks" maxLength={2000} rows={2} defaultValue={student.remarks ?? ""} placeholder="本人確認した到着・退出情報など" /></label>
      </>}
      {!returning && <label>理由の例<select defaultValue="" onChange={e => {
        const field = e.currentTarget.form?.elements.namedItem("reason");
        if (field instanceof HTMLTextAreaElement && e.target.value) { field.value = e.target.value; field.focus(); }
      }}><option value="">自由入力</option><option>教室で本人の出席を確認</option><option>カメラ不具合のため本人を確認</option><option>公認欠席の申請を確認</option></select></label>}
      <label>{request ? "学生への回答（承認時は訂正履歴にも保存）" : "訂正理由"}<textarea name="reason" required maxLength={1000} rows={3} /></label>{error && <p role="alert" className="error">{error}</p>}
      <div className="actions"><button disabled={busy}>{busy ? "保存中…" : request ? returning ? "差し戻す" : "訂正して承認" : "理由を記録して保存"}</button><button type="button" className="secondary" disabled={busy} onClick={onClose}>戻る</button></div></form></dialog>;
}
