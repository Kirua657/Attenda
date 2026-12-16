"use client";
import { useEffect, useState } from "react";
import { api, errorMessage } from "@/lib/api";
import type { SeatView } from "@/types/reporting";
import SeatEditor, { type Arrangement } from "@/screens/admin/SeatEditor";
import css from "@/screens/admin/Seating.module.css";

type Move = { historyId: string; changedAt: string; reason: string; studentNo: string; displayName: string; fromSeat: string | null; toSeat: string | null; changedBy: string };
type Source = { lessonId: string; lessonDate: string; periodNo: number | null; subjectName: string; courseCode: string };

function arrangement(data: SeatView): Arrangement {
  return {
    assigned: Object.fromEntries(data.seats.flatMap(seat => seat.studentId ? [[seat.studentId, seat.seatId]] : [])),
    excluded: data.seats.filter(seat => seat.excluded).map(seat => seat.seatId),
  };
}

/**
 * 教員の座席設定。教室と座席配置は管理者が決め、教員は担当授業の学生を席に割り当てる。
 * 受付開始前は全体を割り当て、開始後は学生が別の席に座ったときに席だけを移す（出席記録は変わらない）。
 */
export default function TeacherSeatPanel({ lessonId, onMoved }: { lessonId: string; onMoved: () => void }) {
  const base = `/api/teacher/lessons/${lessonId}`;
  const [data, setData] = useState<SeatView & { moves?: Move[] } | null>(null);
  const [draft, setDraft] = useState<Arrangement>({ assigned: {}, excluded: [] });
  const [reset, setReset] = useState(0), [reload, setReload] = useState(0);
  const [busy, setBusy] = useState(false), [error, setError] = useState(""), [notice, setNotice] = useState("");
  const [sources, setSources] = useState<Source[]>(), [source, setSource] = useState("");
  const [student, setStudent] = useState(""), [seat, setSeat] = useState(""), [reason, setReason] = useState("");

  useEffect(() => {
    const controller = new AbortController();
    api<SeatView & { moves?: Move[] }>(`${base}/seats`, { signal: controller.signal })
      .then(view => { setData(view); setDraft(arrangement(view)); setError(""); })
      .catch(e => { if (!controller.signal.aborted) setError(errorMessage(e)); });
    return () => controller.abort();
  }, [base, reload]);

  if (!data) return error ? <p role="alert" className="error">{error}</p> : <p aria-busy="true">座席を読み込んでいます…</p>;
  const state = data.lesson.attendanceState;
  const seats = data.seats;
  const students = [...seats.flatMap(s => s.student ? [s.student] : []), ...data.unassigned]
    .sort((a, b) => (a.attendanceNo ?? 99999) - (b.attendanceNo ?? 99999) || a.studentNo.localeCompare(b.studentNo));
  const saved = arrangement(data);
  const dirty = seats.some(s => !!s.excluded !== draft.excluded.includes(s.seatId)) ||
    [...new Set([...Object.keys(saved.assigned), ...Object.keys(draft.assigned)])].some(id => (saved.assigned[id] ?? "") !== (draft.assigned[id] ?? ""));

  async function run(task: () => Promise<string>) {
    setBusy(true); setError(""); setNotice("");
    try { setNotice(await task()); } catch (e) { setError(errorMessage(e)); } finally { setBusy(false); }
  }
  const save = () => run(async () => {
    const view = await api<SeatView>(`${base}/seat-assignments`, { method: "PUT", body: {
      revision: data.revision, excludedSeatIds: draft.excluded,
      items: Object.entries(draft.assigned).filter(([, id]) => id).map(([studentId, seatId]) => ({ studentId, seatId })),
    } });
    setData(view); setDraft(arrangement(view)); setReset(v => v + 1); onMoved();
    return "座席割当を保存しました。";
  });
  const copy = () => run(async () => {
    const from = await api<SeatView>(`/api/teacher/lessons/${source}/seats`);
    const eligible = new Set(students.map(s => s.studentId));
    const usable = new Set(seats.filter(s => s.isActive || s.excluded).map(s => s.seatId));
    const assigned = Object.fromEntries(from.seats.flatMap(s => s.studentId && eligible.has(s.studentId) && usable.has(s.seatId) ? [[s.studentId, s.seatId]] : []));
    setDraft({ assigned, excluded: from.seats.filter(s => s.excluded && usable.has(s.seatId)).map(s => s.seatId) });
    setReset(v => v + 1); setSources(undefined);
    return `${Object.keys(assigned).length}人の割当をコピーしました。確認して保存してください。`;
  });
  const move = () => run(async () => {
    const view = await api<SeatView & { moves?: Move[] }>(`${base}/seat-moves`, { method: "POST", body: { studentId: student, seatId: seat, reason: reason.trim() || null } });
    setData(view); setDraft(arrangement(view)); setStudent(""); setSeat(""); setReason(""); onMoved();
    return "席を移動しました。出席記録は変わっていません。";
  });

  const message = <>{error && <p role="alert" className="error">{error}</p>}{notice && <p role="status" className="notice">{notice}</p>}</>;
  if (data.lesson.executionStatus === "CANCELLED") return <p className="muted">休講のため座席は設定しません。</p>;
  if (data.usesSeats === false) return <p className="muted">この授業の教室（{data.classroomName}）は座席を使わないため、座席の設定は不要です。</p>;
  if (seats.length === 0) return <p className="notice">この授業には教室・座席配置がまだ設定されていません。教室と配置は管理者が設定します。</p>;

  if (state === "NOT_STARTED") return <section aria-label="座席の割当">
    <p className="muted">{data.classroomName}の座席に学生を割り当てます。受付開始後は、席の移動だけができます。</p>
    {message}
    <SeatEditor key={data.revision + ":" + reset} value={draft} seats={seats} students={students}
      editable busy={busy} change={next => { setDraft(next); setNotice(""); }} />
    <details><summary>別の授業の配置を使う</summary>
      <button className="secondary" disabled={busy} onClick={() => void run(async () => {
        setSources(await api<Source[]>(`${base}/seat-sources`)); setSource(""); return "";
      })}>同じ教室・配置版から探す</button>
      {sources && (sources.length ? <>
        <label>コピー元の授業<select value={source} disabled={busy} onChange={e => setSource(e.target.value)}>
          <option value="">授業を選択</option>
          {sources.map(s => <option key={s.lessonId} value={s.lessonId}>{s.lessonDate}　{s.periodNo ? s.periodNo + "限" : "臨時"}　{s.subjectName}（{s.courseCode}）</option>)}
        </select></label>
        <button disabled={!source || busy} onClick={() => void copy()}>編集中の配置にコピー</button>
      </> : <p>コピーできる保存済みの配置がありません。</p>)}
    </details>
    <div className={css.save}>
      <button disabled={busy || !dirty} onClick={() => void save()}>座席割当を保存</button>
      {dirty && <button className="secondary" disabled={busy} onClick={() => { setDraft(saved); setReset(v => v + 1); setNotice(""); }}>変更を取り消す</button>}
    </div>
  </section>;

  const seatOf = new Map(seats.flatMap(s => s.studentId ? [[s.studentId, s.seatCode]] : []));
  const target = seats.find(s => s.seatId === seat);
  const occupant = target?.studentId && target.studentId !== student ? students.find(s => s.studentId === target.studentId) : undefined;
  return <section aria-label="当日の席の移動">
    <p className="muted">学生が割り当てと違う席に座ったときに、席だけを移します。出席記録は変わらず、移動は履歴に残ります。移動先に別の学生がいる場合は2人の席を入れ替えます。</p>
    {message}
    <div className="form-grid">
      <label>学生<select value={student} disabled={busy} onChange={e => setStudent(e.target.value)}>
        <option value="">学生を選択</option>
        {students.map(s => <option key={s.studentId} value={s.studentId}>{s.attendanceNo ?? "—"}　{s.studentNo} {s.displayName}（{seatOf.get(s.studentId) ?? "未割当"}）</option>)}
      </select></label>
      <label>実際に座った席<select value={seat} disabled={busy} onChange={e => setSeat(e.target.value)}>
        <option value="">席を選択</option>
        {seats.filter(s => s.isActive || s.excluded).map(s => {
          const who = s.studentId ? students.find(x => x.studentId === s.studentId) : undefined;
          return <option key={s.seatId} value={s.seatId}>{s.seatCode}　{who ? who.displayName : s.excluded ? "（使わない席）" : "空席"}</option>;
        })}
      </select></label>
      <label>理由（任意）<input value={reason} maxLength={200} disabled={busy} placeholder="例：前の席が見えにくいため" onChange={e => setReason(e.target.value)} /></label>
    </div>
    {occupant && <p className="notice">{target?.seatCode}には{occupant.displayName}さんが割り当てられています。移動すると2人の席を入れ替えます。</p>}
    <button disabled={busy || !student || !seat || seatOf.get(student) === target?.seatCode} onClick={() => void move()}>席を移動</button>
    <h3>席の移動履歴</h3>
    {!data.moves?.length ? <p className="muted">この授業での席の移動はありません。</p> :
      <div className="table-scroll"><table>
        <thead><tr><th>時刻</th><th>学生</th><th>移動</th><th>理由</th><th>操作者</th></tr></thead>
        <tbody>{data.moves.map(m => <tr key={m.historyId}>
          <td>{new Date(m.changedAt).toLocaleString("ja-JP", { timeZone: "Asia/Tokyo", month: "numeric", day: "numeric", hour: "2-digit", minute: "2-digit" })}</td>
          <td>{m.studentNo} {m.displayName}</td><td>{m.fromSeat ?? "未割当"} → {m.toSeat ?? "未割当"}</td><td>{m.reason}</td><td>{m.changedBy}</td>
        </tr>)}</tbody>
      </table></div>}
  </section>;
}
