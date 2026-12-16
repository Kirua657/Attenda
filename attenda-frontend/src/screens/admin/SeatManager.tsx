"use client";

import { useEffect, useState } from "react";
import Link from "next/link";
import { api, errorMessage } from "@/lib/api";
import { allRows } from "@/lib/admin-api";
import type { AdminRow, SeatView } from "@/types/reporting";
import SeatEditor, { type Arrangement } from "./SeatEditor";
import RoomPicker from "./RoomPicker";
import TeacherSeatPanel from "@/components/teacher/TeacherSeatPanel";
import { today } from "@/lib/date";
import { stateLabels } from "@/components/common/StatusBadge";
import type { AttendanceState } from "@/types/attendance";
import css from "./Seating.module.css";
import styles from "./AdminManager.module.css";

type Layout = {
  layoutVersion: number;
  isCurrent?: boolean;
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

function arrangement(data: SeatView): Arrangement {
  return {assigned: storedAssignments(data),excluded:data.seats.filter(s=>s.excluded).map(s=>s.seatId)};
}

function Assignment({ lessonId, rooms, layoutRevision, back }: {
  back: () => void;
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
  const [layouts, setLayouts] = useState<{ room: string; revision: string; items: Layout[]; error?: string } | null>(null);
  const [layoutBump, setLayoutBump] = useState(0);
  const [size, setSize] = useState({ rows: 5, columns: 6 });
  const [draft,setDraft]=useState<Arrangement>({assigned:{},excluded:[]});
  const values=draft.assigned;
  const [reset,setReset]=useState(0);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const [busy, setBusy] = useState(false);
  const [reload, setReload] = useState(0);
  const [sources,setSources]=useState<{lessonId:string;lessonDate:string;periodNo:number|null;subjectName:string;courseCode:string}[]>();
  const [source,setSource]=useState("");

  async function findSources(){
    setBusy(true);setError("");
    try{setSources(await api<NonNullable<typeof sources>>(paths.record+"/seat-sources"));setSource("")}
    catch(e){setError(errorMessage(e))}
    finally{setBusy(false)}
  }
  async function copySeats(){
    if(!source||!data||!editable||layoutDirty)return;
    setBusy(true);setError("");
    try{
      const from=await api<SeatView>("/api/admin/lessons/"+source+"/seats");
      const eligible=new Set(students.map(student=>student.studentId));
      const usable=new Set(seats.filter(s=>s.isActive||s.excluded).map(s=>s.seatId));
      const assigned=Object.fromEntries(from.seats.flatMap(s=>s.studentId&&eligible.has(s.studentId)&&usable.has(s.seatId)?[[s.studentId,s.seatId]]:[]));
      const excluded=from.seats.filter(s=>s.excluded&&usable.has(s.seatId)).map(s=>s.seatId);
      setDraft({assigned,excluded});setReset(v=>v+1);setSources(undefined);
      setNotice(Object.keys(assigned).length+"人の割当と不使用席"+excluded.length+"席をコピーしました。配置を確認して保存してください。");
    }catch(e){setError(errorMessage(e))}
    finally{setBusy(false)}
  }

  useEffect(() => {
    const controller = new AbortController();
    const options = { signal: controller.signal };
    Promise.all([api<SeatView>(paths.seats, options), api<AdminRow>(paths.record, options)])
      .then(([view, lesson]) => {
        setData(view);
        setRecord(lesson);
        setRoom(String(lesson.classroomId ?? ""));
        setVersion(String(lesson.seatLayoutVersion ?? ""));
        setDraft(arrangement(view));
        setError("");
      }).catch(err => {
        if (!controller.signal.aborted) setError(errorMessage(err));
      });
    return () => controller.abort();
  }, [paths.record, paths.seats, reload]);

  const layoutKey = `${layoutRevision}:${layoutBump}`;
  useEffect(() => {
    if (!room) return;
    const controller = new AbortController();
    api<{ items: Layout[] }>(`/api/admin/classrooms/${room}/layouts`, { signal: controller.signal })
      .then(response => setLayouts({ room, revision: layoutKey, items: response.items }))
      .catch(err => {
        if (!controller.signal.aborted) setLayouts({ room, revision: layoutKey, items: [], error: errorMessage(err) });
      });
    return () => controller.abort();
  }, [room, layoutKey]);

  const currentLayouts = layouts?.room === room && layouts.revision === layoutKey ? layouts : null;
  // 学校外などの座席を使わない教室では、配置を選ばずに授業へ設定する
  const noSeats = rooms.find(item => item.id === room)?.usesSeats === false;
  // 教室を選び直したときは、その教室の標準の配置を自動で使う
  const savedVersion = room && room === String(record?.classroomId ?? "") ? String(record?.seatLayoutVersion ?? "") : "";
  const standard = currentLayouts?.items.find(layout => layout.isCurrent) ?? currentLayouts?.items[0];
  const chosenVersion = noSeats ? "" : version || savedVersion || String(standard?.layoutVersion ?? "");
  const editable = data?.lesson.attendanceState === "NOT_STARTED";
  const saved = data ? storedAssignments(data) : {};
  const hasSavedSeats = Object.keys(saved).length > 0;
  const assignmentDirty = (data?.seats.some(s=>!!s.excluded!==draft.excluded.includes(s.seatId))??false) || [...new Set([...Object.keys(saved), ...Object.keys(values)])]
    .some(id => (values[id] || "") !== (saved[id] || ""));
  const layoutDirty = room !== String(record?.classroomId ?? "") || chosenVersion !== String(record?.seatLayoutVersion ?? "");

  const dirty=!!record&&(assignmentDirty||layoutDirty);
  useEffect(()=>{
    if(!dirty)return;
    function warn(e:BeforeUnloadEvent){e.preventDefault();e.returnValue=true}
    function guard(e:MouseEvent){
      if(e.target instanceof Element && e.target.closest("a[href]") && !confirm("未保存の座席変更を破棄しますか？"))e.preventDefault();
    }
    window.addEventListener("beforeunload",warn);
    document.addEventListener("click",guard,true);
    return ()=>{window.removeEventListener("beforeunload",warn);document.removeEventListener("click",guard,true)};
  },[dirty]);

  async function saveLayout(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!record || !editable || hasSavedSeats || assignmentDirty || busy || (!noSeats && !chosenVersion)) return;
    setBusy(true);
    setError("");
    setNotice("");
    try {
      const updated = await api<AdminRow>(paths.record, {
        method: "PATCH", body: { etag: record.etag, classroomId: room, seatLayoutVersion: noSeats ? null : Number(chosenVersion) },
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

  async function createLayout() {
    if (!room || !editable || busy) return;
    setBusy(true);
    setError("");
    setNotice("");
    try {
      const layout = await api<Layout>(`/api/admin/classrooms/${room}/layouts`, {
        method: "POST", body: { rows: size.rows, columns: size.columns },
      });
      setVersion(String(layout.layoutVersion));
      setLayoutBump(value => value + 1);
      setNotice(`${layoutLabel(layout)}を作成しました。「教室と配置を保存」で授業に設定します。`);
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
        body: { revision: data?.revision, excludedSeatIds:draft.excluded, items: Object.entries(values).filter(([, seatId]) => seatId).map(([studentId, seatId]) => ({ studentId, seatId })) },
      });
      setData(view);
      setDraft(arrangement(view));
      setNotice("座席割当を保存しました。");
    } catch (err) {
      setError(errorMessage(err));
    } finally {
      setBusy(false);
    }
  }

  const students = data ? [...data.seats.flatMap(seat => seat.student ? [seat.student] : []), ...data.unassigned]
    .sort((a, b) => (a.attendanceNo ?? 99999) - (b.attendanceNo ?? 99999) || a.studentNo.localeCompare(b.studentNo)) : [];
  const seats = data?.seats ?? [];
  const outdated = data?.seats.filter(seat => seat.studentId && !seat.student && values[seat.studentId]) ?? [];
  const clearing = hasSavedSeats && !Object.values(values).some(Boolean);

  return <div className={styles.seatSteps}>
    <div className={css.current}>
      <div><strong>{data?.lesson.subjectName}</strong>　{data?.lesson.className}　{data?.lesson.lessonDate} {data?.lesson.periodNo?data.lesson.periodNo+"限":""}　{data?.classroomName}</div>
      <button className="secondary compact" disabled={busy} onClick={()=>{if(!dirty||confirm("未保存の座席変更を破棄しますか？"))back()}}>授業を変更</button>
    </div>
    {data && error && <button className="secondary" disabled={busy} onClick={() => {
      setData(null); setReload(value => value + 1);
    }}>入力を破棄して再読み込み</button>}
    {error && <p className="error" role="alert">{error}</p>}
    {notice && <p className="notice" role="status">{notice}</p>}
    {!data || !record ? (error ? <button className="secondary" onClick={() => { setError(""); setReload(value => value + 1); }}>再読み込み</button> :
      <p aria-busy="true">授業の座席を読み込んでいます…</p>) : <>
      <details className={css.room} open={!seats.length}>
        <summary>教室と座席配置の設定</summary>
        {!editable ? <p className="notice">受付を開始した授業です。{data.classroomName ?? "教室未設定"}の座席情報を確認できます。</p> :
          <form onSubmit={saveLayout}>
            <div className="form-grid">
              <fieldset className={css.roomField}>
                <legend>当日の教室</legend>
                <RoomPicker rooms={rooms} value={room} currentId={String(record.classroomId ?? "")}
                  disabled={busy || hasSavedSeats || assignmentDirty} onChange={id => {
                    if (id === room) return;
                    setRoom(id);
                    setVersion("");
                  }} />
              </fieldset>
              {!noSeats && <label>使う座席配置
                <select value={chosenVersion} disabled={busy || !currentLayouts?.items.length || hasSavedSeats || assignmentDirty}
                  required onChange={event => setVersion(event.target.value)}>
                  <option value="">{room && !currentLayouts ? "配置を読み込んでいます…" : "配置を選択"}</option>
                  {currentLayouts?.items.map(layout =>
                    <option key={layout.layoutVersion} value={layout.layoutVersion}>{layoutLabel(layout)}{layout.isCurrent ? "・標準" : ""}</option>)}
                </select>
              </label>}
            </div>
            {currentLayouts?.error && <p className="error" role="alert">{currentLayouts.error}</p>}
            {noSeats && <p className="muted">この教室は座席を使いません。教室を保存すれば、座席を割り当てずに授業を始められます。</p>}
            {!noSeats && currentLayouts && !currentLayouts.error && currentLayouts.items.length === 0 &&
              <div className={css.newLayout}>
                <p className="muted">この教室にはまだ座席配置がありません。行数と列数を決めて作成してください。</p>
                <div className={css.row}>
                  <label>行数<input type="number" min={1} max={30} value={size.rows} disabled={busy}
                    onChange={e => setSize({ ...size, rows: Number(e.target.value) })} /></label>
                  <label>列数<input type="number" min={1} max={30} value={size.columns} disabled={busy}
                    onChange={e => setSize({ ...size, columns: Number(e.target.value) })} /></label>
                  <button type="button" className="secondary" disabled={busy || !(size.rows >= 1 && size.rows <= 30 && size.columns >= 1 && size.columns <= 30)}
                    onClick={() => void createLayout()}>この教室の座席配置を作成</button>
                </div>
              </div>}
            {hasSavedSeats && <p className="muted">教室や配置を変更するには、今の割当を解除して保存してください。</p>}
            {!hasSavedSeats && assignmentDirty && <p className="muted">入力中の割当を保存するか、選択を元に戻すと配置を変更できます。</p>}
            <button disabled={busy || hasSavedSeats || assignmentDirty || !layoutDirty ||
              (!noSeats && !currentLayouts?.items.some(layout => String(layout.layoutVersion) === chosenVersion))}>教室と配置を保存</button>
          </form>}
      </details>
      <section className={css.assign}>
        {!editable&&data.lesson.executionStatus!=="CANCELLED"&&seats.length>0&&data.usesSeats!==false&&<details className={css.room}>
          <summary>当日の席の移動（受付開始後）</summary>
          <TeacherSeatPanel lessonId={lessonId} onMoved={()=>{setData(null);setReload(v=>v+1)}} />
        </details>}
        {!editable&&<p className="notice">受付開始後のため、全体の割当は変更できません。学生が別の席に座ったときは「当日の席の移動」から席だけを移せます。</p>}
        {editable && outdated.length > 0 && <div className="notice">
          <p>対象期間外の学生に割り当てられた座席が{outdated.length}件あります。解除内容を確認して保存してください。</p>
          <button className="secondary" disabled={busy} onClick={() => {
            const next = { ...values };
            for (const seat of outdated) if (seat.studentId) delete next[seat.studentId];
            setDraft({...draft,assigned:next});
          }}>対象外の割当だけを解除</button>
        </div>}
        {data.usesSeats === false && !layoutDirty ? <p className="muted">この授業の教室（{data.classroomName}）は座席を使わないため、座席の割当は不要です。</p> :
          seats.length === 0 || layoutDirty ? <p className="muted">教室と配置を保存すると、ここで座席を選べます。</p> :
          students.length === 0 && !hasSavedSeats ? <p className="muted">この授業の対象学生がいません。<Link href="/admin/course-students">授業に学生を追加</Link></p> :
            <>
              <SeatEditor key={data.revision+":"+reset} value={draft} seats={seats} students={students}
                editable={editable} busy={busy} change={next=>{setDraft(next);setNotice("")}}/>
              {editable&&<details><summary>別の授業の配置を使う</summary>
                <button disabled={busy||layoutDirty} className="secondary" onClick={findSources}>同じ教室・配置版から探す</button>
                {sources&&(sources.length?<><label>コピー元の授業<select disabled={busy} value={source} onChange={e=>setSource(e.target.value)}>
                  <option value="">授業を選択</option>{sources.map(s=><option key={s.lessonId} value={s.lessonId}>{s.lessonDate}　{s.periodNo?s.periodNo+"限":"臨時"}　{s.subjectName}（{s.courseCode}）</option>)}
                </select></label><button disabled={!source||busy} onClick={copySeats}>編集中の配置にコピー</button></>:<p>コピーできる保存済みの配置がありません。</p>)}
              </details>}
              {editable && <div className={css.save}>
                <button disabled={busy || !assignmentDirty || outdated.length > 0} onClick={() => void saveAssignments()}>
                  {clearing ? "全員の割当解除を保存" : "当日の座席割当を保存"}
                </button>
                {assignmentDirty&&<button className="secondary" disabled={busy} onClick={()=>{setDraft(arrangement(data));setReset(v=>v+1);setNotice("")}}>変更を取り消す</button>}
                {Object.keys(values).length>0&&<button className="secondary" disabled={busy} onClick={()=>{setDraft({...draft,assigned:{}});setReset(v=>v+1);setNotice("")}}>全員を未割当にする</button>}
              </div>}
            </>}
      </section>
    </>}
  </div>;
}

type Option={lessonId:string;periodNo:number|null;className:string;subjectName:string;courseCode:string;
  classroomName:string|null;teacher:string;start:string;attendanceState:AttendanceState;deliveryMode:string};
type Options={items:Option[];previous:string|null;following:string|null};

export default function SeatManager() {
  const [rooms, setRooms] = useState<AdminRow[]>([]);
  const [date,setDate]=useState(today);
  const [filter,setFilter]=useState("");
  const [group,setGroup]=useState("");
  const [onlyReady,setOnlyReady]=useState(false);
  const [options,setOptions]=useState<Options>();
  const [loadError,setLoadError]=useState("");
  const [retry,setRetry]=useState(0);
  const [limit,setLimit]=useState(8);
  const [lesson, setLesson] = useState("");
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const [busy, setBusy] = useState(false);
  const [layoutRevision, setLayoutRevision] = useState(0);

  useEffect(() => {
    const controller = new AbortController();
    allRows("classrooms", controller.signal).then(setRooms)
      .catch(err => { if (!controller.signal.aborted) setError(errorMessage(err)); });
    return () => controller.abort();
  }, []);

  useEffect(()=>{
    const c=new AbortController();
    api<Options>("/api/admin/seat-options?date="+date,{signal:c.signal}).then(res=>{
      if(!c.signal.aborted)setOptions(res);
    }).catch(e=>{if(!c.signal.aborted)setLoadError(errorMessage(e))});
    return ()=>c.abort();
  },[date,retry]);
  function moveDate(day:string){
    if(!day||day===date)return;
    setOptions(undefined);setLimit(8);setLoadError("");setDate(day);setGroup("");
  }
  const matches=options?.items.filter(l=>(!onlyReady||l.attendanceState==="NOT_STARTED")&&(!group||l.className===group)&&
    [l.subjectName,l.teacher,l.courseCode,l.className,l.classroomName].join(" ").toLowerCase().includes(filter.trim().toLowerCase()))??[];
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
    {!lesson ? <section className={css.picker}>
      <h2>授業を選ぶ</h2>
      <div className={css.row}>
        <button className="secondary" disabled={!options?.previous} onClick={()=>moveDate(options!.previous!)}>‹ 前の授業日</button>
        <input aria-label="授業日" type="date" value={date} onChange={e=>moveDate(e.target.value)}/>
        <button className="secondary" disabled={!options?.following} onClick={()=>moveDate(options!.following!)}>次の授業日 ›</button>
        <button className="secondary" onClick={()=>moveDate(today())}>今日</button>
      </div>
      <div className={css.row}>
        <select aria-label="クラス" value={group} onChange={e=>{setGroup(e.target.value);setLimit(8)}}>
          <option value="">すべてのクラス</option>
          {Array.from(new Set(options?.items.map(l=>l.className))).sort().map(n=><option key={n}>{n}</option>)}
        </select>
        <input type="search" placeholder="科目・教員・教室で検索" aria-label="授業を検索" value={filter} onChange={e=>{setFilter(e.target.value);setLimit(8)}}/>
        <label className={css.check}><input type="checkbox" checked={onlyReady} onChange={e=>setOnlyReady(e.target.checked)}/>未開始のみ</label>
      </div>
      {loadError?<p role="alert">{loadError} <button onClick={()=>{setLoadError("");setRetry(v=>v+1)}}>再読み込み</button></p>:
        !options?<p>授業を読み込んでいます…</p>:<>
          <p className="muted">{matches.length?matches.length+"件の授業":options.items.length?"条件に合う授業がありません。":"この日に授業はありません。"}</p>
          {matches.slice(0,limit).map(l=><button key={l.lessonId} data-lesson={l.lessonId} className={css.lesson} onClick={()=>setLesson(l.lessonId)}>
            <b>{l.periodNo?l.periodNo+"限":"臨時"}<small>{l.start}〜</small></b>
            <span><strong>{l.subjectName}</strong><small>{l.className} ／ {l.teacher} ／ {l.deliveryMode==="ONLINE"?"Web":l.classroomName??"教室未設定"} ・ {l.courseCode}</small></span>
            <em>{l.attendanceState==="NOT_STARTED"?"座席を設定":stateLabels[l.attendanceState]+"・閲覧"} ›</em>
          </button>)}
          {matches.length>limit&&<button className="secondary" onClick={()=>setLimit(limit+8)}>さらに表示</button>}
        </>}
    </section> : <Assignment key={lesson} lessonId={lesson} rooms={rooms} layoutRevision={layoutRevision}
      back={()=>{setLesson("");setOptions(undefined);setRetry(v=>v+1)}}/>}
    <details className="panel">
      <summary>教室の座席配置を設定する</summary>
      {notice && <p className="notice" role="status">{notice}</p>}
      <p className="muted">本館・別館の教室には標準の配置（6行×8列）が入っています。例外の並び方を使うときに、新しい配置版を作成します。標準の切り替えは<Link href="/admin/classrooms">教室管理</Link>で行えます。</p>
      <form onSubmit={create}>
        <div className="form-grid">
          <label>教室<select name="classroom" required><option value="">選択</option>
            {rooms.filter(item => item.isActive && item.usesSeats !== false).map(item => <option key={item.id} value={item.id}>{item.label}</option>)}
          </select></label>
          <label>行数<input type="number" name="rows" min={1} max={30} defaultValue={5} required /></label>
          <label>列数<input type="number" name="columns" min={1} max={30} defaultValue={6} required /></label>
        </div>
        <button disabled={busy}>新しい配置版を作成</button>
      </form>
    </details>
  </>;
}
