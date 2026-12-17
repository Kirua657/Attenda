"use client";
import Link from "next/link";
import { useCallback, useEffect, useRef, useState, type DragEvent } from "react";
import PublishedLessonEditor, { type LessonDestination } from "./PublishedLessonEditor";
import { api, errorMessage } from "@/lib/api";
import { today } from "@/lib/date";
import type { AdminRow } from "@/types/reporting";
import type { Board, Draft, Group, Slot, Lesson } from "./monthly-types";
import css from "./Monthly.module.css";

function dayOf(date:string){return new Date(date+"T12:00:00").getDay()}
function dates(month:string){
  const [year,m]=month.split("-").map(Number);
  return Array.from({length:new Date(year,m,0).getDate()},(_,i)=>month+"-"+String(i+1).padStart(2,"0"));
}
const dayName=(day:string)=>Number(day.slice(-2))+"日（"+"日月火水木金土"[dayOf(day)]+"）";
const base="/api/admin/monthly/";
const scheduleDragType = "application/x-attenda-schedule";
type DragSource =
  | { kind: "course"; courseId: string }
  | { kind: "draft"; slot: Slot }
  | { kind: "published"; lesson: Lesson };

export default function MonthlyPage(){
  const [groups,setGroups]=useState<Group[]>([]);
  const [id,setId]=useState(""),[month,setMonth]=useState(()=>today().slice(0,7));
  const [error,setError]=useState(""),[busy,setBusy]=useState(false),[dirty,setDirty]=useState(false);
  const [version,reload]=useState(0);
  const [filters,setFilters]=useState({departmentName:"",majorName:"",grade:""});
  const matches=(g:Group,f:typeof filters)=>Object.entries(f).every(([k,v])=>!v||String(g[k as keyof typeof f])===v);
  const filtered=groups.filter(g=>matches(g,filters));
  useEffect(()=>{
    const c=new AbortController();
    api<Group[]>(base+"classes",{signal:c.signal}).then(items=>{
      if(c.signal.aborted)return;
      setGroups(items);
      setId(items[0]?.classId??"");
      if(!items.length)setError("有効なクラスを登録してください。");
    }).catch(e=>{if(!c.signal.aborted)setError(errorMessage(e))});
    return ()=>c.abort();
  },[]);
  useEffect(()=>{
    if(!dirty)return;
    function warn(e:BeforeUnloadEvent){e.preventDefault();e.returnValue=true}
    function guard(e:MouseEvent){
      if(e.target instanceof Element && e.target.closest("a[href]") && !confirm("未保存の変更を破棄して移動しますか？"))e.preventDefault();
    }
    window.addEventListener("beforeunload",warn);
    document.addEventListener("click",guard,true);
    return ()=>{window.removeEventListener("beforeunload",warn);document.removeEventListener("click",guard,true)};
  },[dirty]);
  function leave(){
    if(dirty&&!confirm("下書きに保存していない変更を破棄しますか？"))return false;
    setDirty(false);return true;
  }
  const url=base+id+"/"+month;
  return <>
    <div className={css.heading}>
      <h1>月間時間割</h1>
      <details><summary>クラスを絞り込む</summary>{(["departmentName","majorName","grade"] as const).map((k,i)=><label key={k}>{["学科","専攻","学年"][i]}<select value={filters[k]} disabled={busy} onChange={e=>{
        const next={...filters,[k]:e.target.value};
        const candidates=groups.filter(g=>matches(g,next));
        const nextId=candidates.find(g=>g.classId===id)?.classId??candidates[0]?.classId??"";
        if(nextId!==id&&!leave())return;
        setFilters(next);setId(nextId);
      }}><option value="">すべて</option>{[...new Set(groups.map(g=>g[k]).filter(v=>v!=null))].sort().map(v=><option key={v} value={v}>{v}</option>)}</select></label>)}</details>
      <label>対象クラス<select disabled={busy} value={id} onChange={e=>{if(leave())setId(e.target.value)}}>
        {!filtered.length&&<option value="">該当するクラスなし</option>}
        {filtered.map(g=><option key={g.classId} value={g.classId}>{g.academicYear}年度　{g.className}（{g.grade}年）</option>)}
      </select></label>
      <label>対象月<input type="month" min="2000-01" max="2999-12" disabled={busy} value={month}
        onChange={e=>{if(e.target.value&&e.target.validity.valid&&leave())setMonth(e.target.value)}}/></label>
    </div>
    {error&&<p role="alert">{error} <Link href="/admin/classes">クラス管理</Link></p>}
    {id&&<Loader key={url+":"+version} url={url} month={month} busy={busy} setBusy={setBusy}
      dirty={dirty} setDirty={setDirty} retry={()=>{if(leave())reload(v=>v+1)}}/>}
  </>;
}
type Props={url:string;month:string;busy:boolean;dirty:boolean;setBusy:(v:boolean)=>void;setDirty:(v:boolean)=>void;retry:()=>void};
function Loader(props:Props){
  const [data,setData]=useState<Board>(),[error,setError]=useState("");
  useEffect(()=>{
    const c=new AbortController();
    api<Board>(props.url,{signal:c.signal}).then(setData).catch(e=>{if(!c.signal.aborted)setError(errorMessage(e))});
    return ()=>c.abort();
  },[props.url]);
  if(error)return <p role="alert">{error} <button onClick={props.retry}>再試行</button></p>;
  return data?<Editor {...props} initial={data}/>:<p>時間割を読み込んでいます…</p>;
}

function Editor({initial,url,month,busy,setBusy,dirty,setDirty,retry}:Props&{initial:Board}){
  const [board,setBoard]=useState(initial);
  const [slots,setSlots]=useState(initial.draft.slots);
  const [undo,setUndo]=useState<Slot[][]>([]);
  const [publishedEdit, setPublishedEdit] = useState<{ id: string; destination?: LessonDestination }>();
  const [dragSource, setDragSource] = useState<DragSource>();
  const [dropTarget, setDropTarget] = useState("");
  const saving=useRef(false);
  const [picked,pick]=useState(initial.courses[0]?.courseId??"");
  const [search,setSearch]=useState(""),[notice,setNotice]=useState(""),[error,setError]=useState("");
  const [edit,setEdit]=useState<Slot>(),[original,setOriginal]=useState<Slot>(),[live,setLive]=useState<Lesson>();
  const dialog=useRef<HTMLDialogElement>(null),preview=useRef<HTMLDialogElement>(null);
  const course=(id:string)=>board.courses.find(c=>c.courseId===id);
  const teacher=(id:string)=>board.teachers.find(t=>t.teacherId===id)?.name??"担当を選択";
  const place=(slot:Slot)=>slot.online?"Web":board.rooms.find(r=>r.roomId===slot.roomId)?.name??"教室未定";

  const visible=board.courses.filter(c=>[c.subjectName,c.courseCode,c.typeName,teacher(c.teacherId)].join(" ").toLowerCase().includes(search.trim().toLowerCase()));
  const selected=visible.find(c=>c.courseId===picked);
  const frequent=Math.min(3,visible.filter(c=>c.uses>0).length);
  const days=dates(month);
  const [week,setWeek]=useState<number | null>(null);
  const [compact,setCompact]=useState(true);
  const weeks:string[][]=[];
  for(const day of days) {
    if(!weeks.length || dayOf(day)===1) weeks.push([]);
    weeks[weeks.length-1].push(day);
  }
  const visibleDays=week===null?days:weeks[week];
  const currentDay=today();
  const [weekday,setWeekday]=useState("1"),[batchPeriod,setBatchPeriod]=useState(String(board.periods[0]?.number??""));
  function addMany(candidates:Slot[]){
    const next=[...slots];
    for(const slot of candidates){
      const c=course(slot.courseId);
      if(!c||slot.date<c.startsOn||slot.date>c.endsOn||!days.includes(slot.date))continue;
      if(board.events.some(e=>e.noClasses&&slot.date>=e.startsOn&&slot.date<=e.endsOn))continue;
      if(!board.periods.some(p=>p.number===slot.period)||!board.teachers.some(t=>t.teacherId===slot.teacherId)
        ||(slot.roomId&&!board.rooms.some(r=>r.roomId===slot.roomId)))continue;
      if([...next,...board.lessons].some(s=>s.date===slot.date&&s.period===slot.period&&s.courseId===slot.courseId))continue;
      next.push(slot);
    }
    const added=next.length-slots.length;
    if(added)change(next);
    setNotice(added+"件を下書きに追加、"+(candidates.length-added)+"件をスキップしました。");
  }
  async function copyMonth(){
    const previous=new Date(month+"-01T12:00:00Z");
    previous.setUTCMonth(previous.getUTCMonth()-1);
    setBusy(true);setError("");
    try{
      const past=await api<Board>(url.slice(0,-7)+previous.toISOString().slice(0,7));
      const copies:Slot[]=[];
      for(const s of past.lessons){
        if(s.cancelled||s.isMakeup||s.period===null)continue;
        const week=Math.floor((Number(s.date.slice(-2))-1)/7);
        const day=days.filter(d=>dayOf(d)===dayOf(s.date))[week];
        if(day)copies.push({date:day,period:s.period,courseId:s.courseId,teacherId:s.teacherId,roomId:s.roomId,online:s.online});
      }
      addMany(copies);
    }catch(e){setError(errorMessage(e))}finally{setBusy(false)}
  }
  function change(next:Slot[]){
    setUndo([...undo.slice(-49),slots]);setSlots(next);setDirty(JSON.stringify(next)!==JSON.stringify(board.draft.slots));setNotice("");setError("");
  }
  function create(date:string,period:number,courseId=picked):Slot{
    const c=course(courseId);
    const usual=board.defaults.find(d=>d.courseId===courseId&&d.periodNo===period&&d.dayOfWeek===(dayOf(date)||7));
    return {courseId,date,period,teacherId:c?.teacherId??"",roomId:usual?.roomId??c?.roomId??null,online:false};
  }
  function dateIssue(date: string, courseId: string) {
    const c = course(courseId);
    if (!c || date < c.startsOn || date > c.endsOn) return "この日は授業の学期外です。";
    if (board.events.some(event => event.noClasses && date >= event.startsOn && date <= event.endsOn)) {
      return "この日は授業を行わない日です。";
    }
    return "";
  }
  function apply(slot:Slot,old?:Slot){
    const issue = dateIssue(slot.date, slot.courseId);
    if (issue) return issue;
    const other=slots.filter(s=>s!==old);
    if([...other,...board.lessons].some(s=>s.courseId===slot.courseId&&s.date===slot.date&&s.period===slot.period))return "同じ授業がこの時限にあります。";
    change([...other,slot]);return "";
  }
  function startDrag(event: DragEvent<HTMLButtonElement>, source: DragSource) {
    event.dataTransfer.setData(scheduleDragType, source.kind);
    event.dataTransfer.effectAllowed = source.kind === "course" ? "copy" : "move";
    setDragSource(source);
  }
  function endDrag() {
    setDragSource(undefined);
    setDropTarget("");
  }
  function dropOn(event: DragEvent<HTMLTableCellElement>, date: string, period: Board["periods"][number]) {
    if (!dragSource || !event.dataTransfer.types.includes(scheduleDragType)) return;
    event.preventDefault();
    endDrag();
    if (busy) return;
    if (dragSource.kind === "course") {
      setError(apply(create(date, period.number, dragSource.courseId)));
      return;
    }

    const source = dragSource.kind === "draft" ? dragSource.slot : dragSource.lesson;
    if (source.date === date && source.period === period.number) return;
    if (dragSource.kind === "draft") {
      setError(apply({ ...dragSource.slot, date, period: period.number }, dragSource.slot));
      return;
    }

    const issue = dateIssue(date, source.courseId);
    if (issue) {
      setError(issue);
      return;
    }
    if (!dirty && dragSource.lesson.attendanceState === "NOT_STARTED") {
      setPublishedEdit({ id: dragSource.lesson.lessonId, destination: { date, period } });
    }
  }
  function details(slot?:Slot,lesson?:Lesson){
    setEdit(slot);setOriginal(slot);setLive(lesson);setError("");dialog.current?.showModal();
  }
  const save=useCallback(async ()=>{
    if(saving.current)return;
    saving.current=true;
    setBusy(true);setNotice("");setError("");
    try{
      const draft=await api<Draft>(url,{method:"PUT",body:{revision:board.draft.revision,slots}});
      setBoard(previous=>({...previous,draft}));setDirty(false);setNotice("下書きを保存しました。");
    }catch(e){setError(errorMessage(e))}
    finally{saving.current=false;setBusy(false)}
  },[url,board.draft.revision,slots,setBusy,setDirty]);
  useEffect(()=>{
    if(!dirty||busy||error||publishedEdit||dragSource)return;
    const timer=setTimeout(()=>void save(),1500);
    return ()=>clearTimeout(timer);
  },[dirty,busy,error,publishedEdit,dragSource,save]);
  async function removePublished(lesson: Lesson) {
    if (busy || dirty) return;
    setBusy(true);
    setError("");
    try {
      const path = "/api/admin/lessons/" + lesson.lessonId;
      const row = await api<AdminRow>(path);
      if (!confirm(String(row.label) + " を時間割から削除しますか？ 座席割当も削除され、元に戻せません。")) return;
      await api<void>(path + "?etag=" + encodeURIComponent(row.etag), { method: "DELETE" });
      setBoard(previous => ({ ...previous, lessons: previous.lessons.filter(item => item.lessonId !== lesson.lessonId) }));
      dialog.current?.close();
      setNotice("公開済みの授業を削除しました。");
    } catch (error) {
      setError(errorMessage(error));
    } finally {
      setBusy(false);
    }
  }
  async function publish(){
    preview.current?.close();setBusy(true);setError("");setNotice("");
    try{
      const result=await api<{added:number}>(url+"/publish?revision="+board.draft.revision,{method:"POST"});
      setNotice(result.added+"件を公開しました。担当教員と履修者の予定に反映されました。");
      setSlots([]);setUndo([]);setDirty(false);
      setBoard(await api<Board>(url));
    }catch(e){setError(errorMessage(e))}
    finally{setBusy(false)}
  }
  const other=board.lessons.filter(l=>visibleDays.includes(l.date)).filter(l=>!board.periods.some(p=>p.number===l.period));
  function published(l:Lesson){
    const movable = !busy && !dirty && !l.cancelled && l.attendanceState === "NOT_STARTED";
    return <button key={l.lessonId} className={css.live} title={[l.subjectName,l.online?"Web":l.room??"教室未定",l.teacher].join(" ／ ")} onClick={()=>details(undefined,l)}
      draggable={movable} onDragStart={event => { if (movable) startDrag(event, { kind: "published", lesson: l }); }}
      onDragEnd={endDrag}>
      {l.cancelled?"休講 ・ ":l.isMakeup?"補講 ・ ":""}{l.subjectName}<small>{l.online?"Web":l.room??"教室未定"} · {l.teacher}</small></button>;
  }
  function list(start:number,end?:number){
    return visible.slice(start,end).map(c=><button key={c.courseId} aria-pressed={picked===c.courseId} onClick={()=>pick(c.courseId)}
      draggable={!busy} onDragStart={event => startDrag(event, { kind: "course", courseId: c.courseId })}
      onDragEnd={endDrag}>
      {c.subjectName}<small>{teacher(c.teacherId)} · {c.courseCode}</small></button>);
  }
  return <>
    <div className={css.tools}>
      <span className={css.label} data-draft={dirty||slots.length>0||undefined}>{dirty?"未保存":slots.length?"下書き保存済み":board.lessons.length?"公開済み":"新規作成"}{slots.length?"　追加 "+slots.length+"件":""}</span>
      <button className="secondary compact" disabled={busy||!undo.length} onClick={()=>{
        const prev=undo.at(-1)!;setSlots(prev);setUndo(undo.slice(0,-1));setDirty(JSON.stringify(prev)!==JSON.stringify(board.draft.slots));setError("");
      }}>元に戻す</button>
      <button className="secondary" disabled={busy||!dirty} onClick={save}>下書き保存</button>
      <button className="secondary" disabled={busy||dirty} onClick={()=>window.location.assign(url+"/excel")}>Excel出力</button>
      <button disabled={busy||dirty||!slots.length} onClick={()=>preview.current?.showModal()}>公開前に確認</button>
    </div>
    {dirty&&<p className={css.sub}>{error?"変更は未保存です。":"下書きを自動保存します。"}</p>}
    {error&&<p role="alert" className="error">{error} <button className="secondary compact" disabled={busy} onClick={retry}>再読み込み</button></p>}
    {notice&&<p role="status" className="notice">{notice}</p>}
    <fieldset disabled={busy} className={css.layout}>
      <aside className={css.palette}>
        <h2>授業を選ぶ</h2>
        <input type="search" placeholder="科目・教員・区分を検索" aria-label="授業を検索" value={search} onChange={e=>setSearch(e.target.value)}/>
        <div className={css.options}>
          {!visible.length?<p>{search?"該当する授業がありません。":"この月の授業編成がありません。"}</p>:
          search?list(0):<>
            {visible[0].uses>0&&<h3>よく使う授業</h3>}
            {list(0,frequent)}
            {visible.length>frequent&&<h3>{frequent?"ほかの授業":"授業一覧"}</h3>}
            {list(frequent)}
          </>}
        </div>
        {selected&&<div className={css.info}>
          <b>{selected.subjectName}</b>
          <small>{selected.typeName} ／ 必要率 {selected.requiredNumerator}/{selected.requiredDenominator}</small>
          <small>月内の履修者 {selected.students}人</small>
          <small>担当　{teacher(selected.teacherId)}</small>
        </div>}
        <Link href="/admin/courses">授業編成を管理 →</Link>
        <Link href="/admin/course-students">履修者を設定 →</Link>
      </aside>
      <section className={css.grid}>
        <div className={css.switches} role="group" aria-label="時間割の表示範囲">
          <button type="button" aria-pressed={week===null} onClick={()=>setWeek(null)}>月全体</button>
          {weeks.map((dates,index)=>{
            const start=Number(dates[0].slice(-2)), end=Number(dates[dates.length-1].slice(-2));
            return <button type="button" key={start} aria-pressed={week===index} onClick={()=>setWeek(index)}>
              {start===end?start:start+"〜"+end}日
            </button>;
          })}
          <button type="button" aria-pressed={compact} onClick={()=>setCompact(!compact)}>コンパクト</button>
        </div>
        <details><summary>繰り返し入力・前月コピー</summary>
          <label>曜日<select value={weekday} onChange={e=>setWeekday(e.target.value)}>{Array.from("日月火水木金土",(d,i)=><option key={d} value={i}>{d}曜日</option>)}</select></label>
          <label>時限<select value={batchPeriod} onChange={e=>setBatchPeriod(e.target.value)}>{board.periods.map(p=><option key={p.number} value={p.number}>{p.number}限</option>)}</select></label>
          <button disabled={!selected||!batchPeriod} onClick={()=>addMany(days.filter(d=>dayOf(d)===Number(weekday)).map(d=>create(d,Number(batchPeriod))))}>選択科目をこの月の各週に追加</button>
          <button className="secondary" onClick={copyMonth}>前月の公開授業を同じ週・曜日にコピー</button>
        </details>
        <div className={css.legend}>
          <b>{Number(month.slice(-2))}月</b> 月全体の公開済み {board.lessons.length}件
          {slots.length>0 && <span>下書き {slots.length}件</span>}
          <p className={css.hint}>ドラッグで配置・移動 ／ ＋で選択中の授業を追加</p>
        </div>
        {!board.periods.length?<Link href="/admin/periods">時限を登録してください</Link>:
        <div key={week??"month"} className={compact?css.scroll+" "+css.compact:css.scroll}><table style={{minWidth:76+board.periods.length*124}}>
          <thead><tr><th>日付</th>{board.periods.map(p=><th key={p.number}>{p.number}限<small>{p.start.slice(0,5)}〜{p.end.slice(0,5)}</small></th>)}</tr></thead>
          <tbody>{visibleDays.map(day=><tr key={day} aria-current={day===currentDay?"date":undefined} className={dayOf(day)%6===0?css.weekend:""}>
            <th scope="row">{dayName(day)}{board.events.filter(e=>day>=e.startsOn&&day<=e.endsOn).map(e=><small key={e.eventName+e.startsOn}>{e.eventName}</small>)}</th>
            {board.periods.map(p=>{
              const matches=(s:Slot|Lesson)=>s.date===day&&s.period===p.number;
              const saved=board.lessons.filter(matches),pending=slots.filter(matches);
              const cell = day + "/" + p.number;
              return <td key={p.number} data-drop-target={dropTarget === cell || undefined}
                onDragOver={event => {
                  if (busy || !dragSource || !event.dataTransfer.types.includes(scheduleDragType)) return;
                  event.preventDefault();
                  event.dataTransfer.dropEffect = dragSource.kind === "course" ? "copy" : "move";
                  setDropTarget(cell);
                }}
                onDragLeave={event => {
                  if (event.relatedTarget instanceof Node && event.currentTarget.contains(event.relatedTarget)) return;
                  setDropTarget(current => current === cell ? "" : current);
                }}
                onDrop={event => dropOn(event, day, p)}>
                <div className={css.slot}><div>{saved.map(published)}
                {pending.map(s=><button key={s.courseId} className={css.draft} title={[course(s.courseId)?.subjectName,place(s),teacher(s.teacherId)].join(" ／ ")} onClick={()=>details(s)}
                  draggable={!busy} onDragStart={event => startDrag(event, { kind: "draft", slot: s })} onDragEnd={endDrag}>
                  {course(s.courseId)?.subjectName??"授業を再設定"}<small>{place(s)} · {teacher(s.teacherId)}</small>
                </button>)}</div>
                <button className={saved.length+pending.length?css.extra:css.add} disabled={!selected}
                  aria-label={dayName(day)+p.number+"限に追加"} onClick={()=>setError(apply(create(day,p.number)))}>＋</button></div>
              </td>;
            })}</tr>)}</tbody>
        </table></div>}
        {other.length>0&&<details><summary>臨時授業（{other.length}件）</summary>{other.map(l=><div key={l.lessonId}>{dayName(l.date)} {l.start}〜{l.finish}{published(l)}</div>)}</details>}
      </section>
    </fieldset>
    <dialog ref={dialog} onClose={()=>setError("")} onCancel={event => { if (busy) event.preventDefault(); }}>
      {live&&<><h2>{live.subjectName}</h2><p>{dayName(live.date)}　{live.start}〜{live.finish}</p>
        <p>{live.teacher} ／ {live.online?"Web":live.room??"教室未定"} ／ {live.cancelled?"休講":"公開済み"}</p>
        {error && <p className="error" role="alert">{error}</p>}
        {live.attendanceState === "NOT_STARTED" && <div className={css.tools}>
          <button disabled={busy || dirty} onClick={() => { dialog.current?.close(); setPublishedEdit({ id: live.lessonId }); }}>
            この授業を変更・休講にする
          </button>
          {!live.cancelled && !live.isMakeup && <button className="secondary" disabled={busy || dirty}
            onClick={() => void removePublished(live)}>公開済みの授業を削除</button>}
        </div>}</>}
      {edit&&<><h2>下書きの授業</h2>
        <label>日付<select value={edit.date} onChange={event => setEdit({ ...edit, date: event.target.value })}>
          {days.map(day => <option key={day} value={day}>{dayName(day)}</option>)}
        </select></label>
        <label>時限<select value={edit.period} onChange={event => setEdit({ ...edit, period: Number(event.target.value) })}>
          {board.periods.map(period => <option key={period.number} value={period.number}>{period.number}限</option>)}
        </select></label>
        <label>授業<select value={edit.courseId} onChange={e=>setEdit(create(edit.date,edit.period,e.target.value))}>
          {board.courses.map(c=><option key={c.courseId} value={c.courseId}>{c.subjectName} ／ {c.courseCode}</option>)}</select></label>
        <label>担当教員<select value={edit.teacherId} onChange={e=>setEdit({...edit,teacherId:e.target.value})}>
          {board.teachers.map(t=><option key={t.teacherId} value={t.teacherId}>{t.name}</option>)}</select></label>
        <label>教室・実施形態<select value={edit.online?"web":edit.roomId??""}
          onChange={e=>setEdit({...edit,online:e.target.value==="web",roomId:e.target.value==="web"?null:e.target.value||null})}>
          <option value="">教室未定</option><option value="web">Web授業</option>
          {board.rooms.map(r=><option key={r.roomId} value={r.roomId}>{r.name}</option>)}</select></label>
        {error&&<p role="alert">{error}</p>}
        <div className={css.tools}>
          <button onClick={()=>{const issue=apply(edit,original);if(issue)setError(issue);else dialog.current?.close()}}>変更を反映</button>
          <button className="secondary" onClick={()=>{change(slots.filter(s=>s!==original));dialog.current?.close()}}>下書きから削除</button>
        </div></>}
      <button className="secondary" disabled={busy} onClick={()=>dialog.current?.close()}>閉じる</button>
    </dialog>
    {publishedEdit && <PublishedLessonEditor {...publishedEdit} close={() => setPublishedEdit(undefined)} saved={() => {
      setPublishedEdit(undefined);retry();
    }} />}
    <dialog ref={preview}>
      <h2>{board.name}　{month.replace("-","年")}月</h2>
      <p>下書き {slots.length}件を担当教員と各授業の履修者に公開します。公開済みの授業は維持されます。</p>
      {board.courses.filter(c=>slots.some(s=>s.courseId===c.courseId)).map(c=>
        <p key={c.courseId}><b>{c.subjectName}</b>（{c.courseCode}）　{slots.filter(s=>s.courseId===c.courseId).length}時限</p>)}
      <details><summary>公開する授業の詳細</summary>
        {slots.map(s=><p key={s.date+s.period+"/"+s.courseId}>{dayName(s.date)} {s.period}限　{course(s.courseId)?.subjectName} ／ {teacher(s.teacherId)} ／ {place(s)}</p>)}
      </details>
      <div className={css.tools}><button onClick={publish} disabled={busy}>この内容で公開</button>
        <button className="secondary" onClick={()=>preview.current?.close()}>編集に戻る</button></div>
    </dialog>
  </>;
}
