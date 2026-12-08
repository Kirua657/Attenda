"use client";

import { useEffect, useState } from "react";
import Link from "next/link";
import { api, errorMessage } from "@/lib/api";
import { allRows } from "@/lib/admin-api";
import type { AdminRow, SeatView } from "@/types/reporting";
import { AttendanceBadge } from "@/components/common/StatusBadge";
import styles from "./AdminManager.module.css";

type Layout = {
  layoutVersion: number;
  rowCount?: number;
  columnCount?: number;
  seatCount: number;
};

function layoutLabel(layout: Layout) {
  const size = layout.rowCount && layout.columnCount ? `${layout.rowCount}行×${layout.columnCount}列・` : "";
  return `${size}${layout.seatCount}席（配置${layout.layoutVersion}）`;
}

function storedAssignments(data: SeatView) {
  return Object.fromEntries(data.seats.flatMap(seat => seat.studentId ? [[seat.studentId, seat.seatId]] : []));
}

function Assignment({ lessonId, rooms, layoutRevision }: {
  lessonId: string;
  rooms: AdminRow[];
  layoutRevision: number;
}) {
  const paths = {
    record: `/api/admin/lessons/${lessonId}`,
    seats: `/api/admin/lessons/${lessonId}/seats`,
    assignments: `/api/admin/lessons/${lessonId}/seat-assignments`,
  };
  const [data, setData] = useState<SeatView | null>(null);
  const [record, setRecord] = useState<AdminRow | null>(null);
  const [room, setRoom] = useState("");
  const [version, setVersion] = useState("");
  const [layouts, setLayouts] = useState<{ room: string; revision: number; items: Layout[]; error?: string } | null>(null);
  const [values, setValues] = useState<Record<string, string>>({});
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const [busy, setBusy] = useState(false);
  const [reload, setReload] = useState(0);

  useEffect(() => {
    const controller = new AbortController();
    const options = { signal: controller.signal };
    Promise.all([api<SeatView>(paths.seats, options), api<AdminRow>(paths.record, options)])
      .then(([view, lesson]) => {
        setData(view);
        setRecord(lesson);
        setRoom(String(lesson.classroomId ?? ""));
        setVersion(String(lesson.seatLayoutVersion ?? ""));
        setValues(storedAssignments(view));
        setError("");
      }).catch(err => {
        if (!controller.signal.aborted) setError(errorMessage(err));
      });
    return () => controller.abort();
  }, [paths.record, paths.seats, reload]);

  useEffect(() => {
    if (!room) return;
    const controller = new AbortController();
    api<{ items: Layout[] }>(`/api/admin/classrooms/${room}/layouts`, { signal: controller.signal })
      .then(response => setLayouts({ room, revision: layoutRevision, items: response.items }))
      .catch(err => {
        if (!controller.signal.aborted) setLayouts({ room, revision: layoutRevision, items: [], error: errorMessage(err) });
      });
    return () => controller.abort();
  }, [room, layoutRevision]);

  const currentLayouts = layouts?.room === room && layouts.revision === layoutRevision ? layouts : null;
  const editable = data?.lesson.attendanceState === "NOT_STARTED";
  const saved = data ? storedAssignments(data) : {};
  const hasSavedSeats = Object.keys(saved).length > 0;
  const assignmentDirty = [...new Set([...Object.keys(saved), ...Object.keys(values)])]
    .some(id => (values[id] || "") !== (saved[id] || ""));
  const layoutDirty = room !== String(record?.classroomId ?? "") || version !== String(record?.seatLayoutVersion ?? "");

  async function saveLayout(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!record || !editable || hasSavedSeats || assignmentDirty || busy || !version) return;
    setBusy(true);
    setError("");
    setNotice("");
    try {
      const updated = await api<AdminRow>(paths.record, {
        method: "PATCH", body: { etag: record.etag, classroomId: room, seatLayoutVersion: Number(version) },
      });
      setRecord(updated);
      setNotice("教室と座席配置を保存しました。");
      setData(null);
      setReload(value => value + 1);
    } catch (err) {
      setError(errorMessage(err));
    } finally {
      setBusy(false);
    }
  }

  async function saveAssignments() {
    if (!editable || !assignmentDirty || layoutDirty || busy) return;
    setBusy(true);
    setError("");
    setNotice("");
    try {
      const view = await api<SeatView>(paths.assignments, {
        method: "PUT",
        body: { revision: data?.revision, items: Object.entries(values).filter(([, seatId]) => seatId).map(([studentId, seatId]) => ({ studentId, seatId })) },
      });
      setData(view);
      setValues(storedAssignments(view));
      setNotice("座席割当を保存しました。");
    } catch (err) {
      setError(errorMessage(err));
    } finally {
      setBusy(false);
    }
  }

  const students = data ? [...data.seats.flatMap(seat => seat.student ? [seat.student] : []), ...data.unassigned]
    .sort((a, b) => (a.attendanceNo ?? 99999) - (b.attendanceNo ?? 99999) || a.studentNo.localeCompare(b.studentNo)) : [];
  const seats = data?.seats.filter(seat => seat.isActive) ?? [];
  const outdated = data?.seats.filter(seat => seat.studentId && !seat.student && values[seat.studentId]) ?? [];
  const clearing = hasSavedSeats && !Object.values(values).some(Boolean);

  return <div className={styles.seatSteps}>
    {data && error && <button className="secondary" disabled={busy} onClick={() => {
      setData(null); setReload(value => value + 1);
    }}>入力を破棄して再読み込み</button>}
    {error && <p className="error" role="alert">{error}</p>}
    {notice && <p className="notice" role="status">{notice}</p>}
    {!data || !record ? (error ? <button className="secondary" onClick={() => { setError(""); setReload(value => value + 1); }}>再読み込み</button> :
      <p aria-busy="true">授業の座席を読み込んでいます…</p>) : <>
      <section className="panel">
        <h2>教室と配置を選ぶ</h2>
        <p className="muted">{data.lesson.subjectName} ／ {data.lesson.lessonDate}</p>
        {!editable ? <p className="notice">受付を開始した授業です。{data.classroomName ?? "教室未設定"}の座席情報を確認できます。</p> :
          <form onSubmit={saveLayout}>
            <div className="form-grid">
              <label>当日の教室
                <select value={room} disabled={busy || hasSavedSeats || assignmentDirty} required onChange={event => {
                  setRoom(event.target.value);
                  setVersion("");
                }}>
                  <option value="">教室を選択</option>
                  {rooms.filter(item => item.isActive || item.id === record.classroomId).map(item =>
                    <option key={item.id} value={item.id}>{item.label}</option>)}
                </select>
              </label>
              <label>使う座席配置
                <select value={version} disabled={busy || !currentLayouts?.items.length || hasSavedSeats || assignmentDirty}
                  required onChange={event => setVersion(event.target.value)}>
                  <option value="">{room && !currentLayouts ? "配置を読み込んでいます…" : "配置を選択"}</option>
                  {currentLayouts?.items.map(layout =>
                    <option key={layout.layoutVersion} value={layout.layoutVersion}>{layoutLabel(layout)}</option>)}
                </select>
              </label>
            </div>
            {currentLayouts?.error && <p className="error" role="alert">{currentLayouts.error}</p>}
            {currentLayouts && !currentLayouts.error && currentLayouts.items.length === 0 &&
              <p className="muted">この教室の配置がありません。下の「教室の座席配置を設定する」から作成できます。</p>}
            {hasSavedSeats && <p className="muted">教室や配置を変更するには、今の割当を解除して保存してください。</p>}
            {!hasSavedSeats && assignmentDirty && <p className="muted">入力中の割当を保存するか、選択を元に戻すと配置を変更できます。</p>}
            <button disabled={busy || hasSavedSeats || assignmentDirty || !layoutDirty ||
              !currentLayouts?.items.some(layout => String(layout.layoutVersion) === version)}>教室と配置を保存</button>
          </form>}
      </section>
      <section className="panel">
        <h2>学生を席に割り当てる</h2>
        {editable && outdated.length > 0 && <div className="notice">
          <p>対象期間外の学生に割り当てられた座席が{outdated.length}件あります。解除内容を確認して保存してください。</p>
          <button className="secondary" disabled={busy} onClick={() => {
            const next = { ...values };
            for (const seat of outdated) if (seat.studentId) delete next[seat.studentId];
            setValues(next);
          }}>対象外の割当だけを解除</button>
        </div>}
        {seats.length === 0 || layoutDirty ? <p className="muted">教室と配置を保存すると、ここで座席を選べます。</p> :
          students.length === 0 && !hasSavedSeats ? <p className="muted">この授業の対象学生がいません。<Link href="/admin/course-students">授業に学生を追加</Link></p> :
            <>
              <div className="table-scroll"><table>
                <thead><tr><th>出席番号</th><th>学生</th><th>座席</th><th>状態</th></tr></thead>
                <tbody>{students.map(student => <tr key={student.studentId}>
                  <td>{student.attendanceNo ?? "—"}</td>
                  <td>{student.studentNo} {student.displayName}</td>
                  <td><select aria-label={`${student.displayName}の座席`} value={values[student.studentId] ?? ""}
                    disabled={busy || !editable}
                    onChange={event => setValues(current => ({ ...current, [student.studentId]: event.target.value }))}>
                    <option value="">未割当</option>
                    {seats.map(seat => <option key={seat.seatId} value={seat.seatId}>{seat.seatCode}</option>)}
                  </select></td>
                  <td><AttendanceBadge value={student.statusCode} late={student.isLate} early={student.isEarlyLeave} /></td>
                </tr>)}</tbody>
              </table></div>
              {editable && <div className={`actions ${styles.seatActions}`}>
                <button disabled={busy || !assignmentDirty || outdated.length > 0} onClick={() => void saveAssignments()}>
                  {clearing ? "全員の割当解除を保存" : "当日の座席割当を保存"}
                </button>
                {assignmentDirty ? <button className="secondary" disabled={busy} onClick={() => setValues(saved)}>変更を取り消す</button> :
                  hasSavedSeats && <button className="secondary" disabled={busy} onClick={() => setValues({})}>全員を未割当にする</button>}
              </div>}
            </>}
      </section>
    </>}
  </div>;
}

export default function SeatManager() {
  const [rooms, setRooms] = useState<AdminRow[]>([]);
  const [lessons, setLessons] = useState<AdminRow[]>([]);
  const [lesson, setLesson] = useState("");
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const [busy, setBusy] = useState(false);
  const [layoutRevision, setLayoutRevision] = useState(0);

  useEffect(() => {
    const controller = new AbortController();
    Promise.all([allRows("classrooms", controller.signal), allRows("lessons", controller.signal)])
      .then(([roomRows, lessonRows]) => { setRooms(roomRows); setLessons(lessonRows); })
      .catch(err => { if (!controller.signal.aborted) setError(errorMessage(err)); });
    return () => controller.abort();
  }, []);

  async function create(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    setBusy(true);
    setError("");
    setNotice("");
    try {
      const layout = await api<Layout>(`/api/admin/classrooms/${form.get("classroom")}/layouts`, {
        method: "POST",
        body: { rows: Number(form.get("rows")), columns: Number(form.get("columns")) },
      });
      setLayoutRevision(value => value + 1);
      setNotice(`${layoutLabel(layout)}を作成しました。上の「使う座席配置」で選べます。`);
    } catch (err) {
      setError(errorMessage(err));
    } finally {
      setBusy(false);
    }
  }

  return <>
    <h1>座席管理</h1>
    {error && <p className="error" role="alert">{error}</p>}
    <section className="panel">
      <h2>授業を選ぶ</h2>
      <label>割当対象の実施授業
        <select value={lesson} onChange={event => setLesson(event.target.value)}>
          <option value="">日付・時限・科目から選択</option>
          {lessons.map(item => <option key={item.id} value={item.id}>{item.label}</option>)}
        </select>
      </label>
    </section>
    {lesson && <Assignment key={lesson} lessonId={lesson} rooms={rooms} layoutRevision={layoutRevision} />}
    <details className="panel">
      <summary>教室の座席配置を設定する</summary>
      {notice && <p className="notice" role="status">{notice}</p>}
      <p><Link href="/admin/classrooms">教室を登録する</Link></p>
      <form onSubmit={create}>
        <div className="form-grid">
          <label>教室<select name="classroom" required><option value="">選択</option>
            {rooms.filter(item => item.isActive).map(item => <option key={item.id} value={item.id}>{item.label}</option>)}
          </select></label>
          <label>行数<input type="number" name="rows" min={1} max={30} defaultValue={5} required /></label>
          <label>列数<input type="number" name="columns" min={1} max={30} defaultValue={6} required /></label>
        </div>
        <button disabled={busy}>新しい配置版を作成</button>
      </form>
    </details>
  </>;
}
