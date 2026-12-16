"use client";

import { useState } from "react";
import type { RosterStudent } from "@/types/attendance";
import type { Seat } from "@/types/reporting";
import { AttendanceBadge } from "@/components/common/StatusBadge";
import css from "./Seating.module.css";

export type Arrangement = { assigned: Record<string,string>; excluded: string[] };
type Props = {
  seats: Seat[]; students: RosterStudent[]; value: Arrangement;
  change: (value: Arrangement) => void; editable: boolean; busy: boolean;
};
type Mode = "move" | "exclude" | "start";
const key = "application/x-attenda-student";
const numberLabel = (student: RosterStudent) => student.attendanceNo == null ? "—" : String(student.attendanceNo).padStart(2,"0");

function shuffle(people: RosterStudent[]) {
  for(let i=people.length-1;i>0;i--){
    const j=Math.floor(Math.random()*(i+1));
    [people[i],people[j]]=[people[j],people[i]];
  }
}

export default function SeatEditor({seats,students,value,change,editable,busy}:Props) {
  const [mode,setMode]=useState<Mode>("move");
  const [selected,select]=useState("");
  const [start,setStart]=useState("");
  const [direction,setDirection]=useState("right");
  const [scope,setScope]=useState("all");
  const [filter,setFilter]=useState("");
  const [onlyFree,setOnlyFree]=useState(false);
  const [past,setPast]=useState<Arrangement[]>([]);
  const [message,tell]=useState("");
  const [over,setOver]=useState("");
  const {assigned,excluded}=value;
  const roster=new Map(students.map(s=>[s.studentId,s]));
  const bySeat=new Map(Object.entries(assigned).map(([student,seat])=>[seat,student]));
  const available=seats.filter(s=>(s.isActive||s.excluded)&&!excluded.includes(s.seatId));
  const unassigned=students.filter(s=>!assigned[s.studentId]);
  const shown=(onlyFree?unassigned:students).filter(s=>
    [s.studentNo,s.displayName,numberLabel(s)].join(" ").toLowerCase().includes(filter.trim().toLowerCase()));
  const active=roster.get(selected);
  const columns=Math.max(1,...seats.map(s=>s.columnPosition));
  const origin=available.find(s=>s.seatId===start);
  function record(next:Arrangement,text=""){
    if(!editable||busy)return;
    setPast([...past.slice(-39),value]);change(next);select("");tell(text);
  }
  function choose(id:string){
    setMode("move");select(id===selected?"":id);tell("");
  }
  function remove(id:string){
    const next={...assigned};delete next[id];record({...value,assigned:next});
  }
  function place(id:string,target:string){
    if(!roster.has(id)||!available.some(s=>s.seatId===target))return;
    const previous=assigned[id], other=bySeat.get(target);
    if(other===id){select("");return}
    const next={...assigned,[id]:target};
    if(other){
      if(previous)next[other]=previous;
      else delete next[other];
    }
    record({...value,assigned:next},other?(previous?"席を入れ替えました。":(roster.get(other)?.displayName??"元の学生")+"さんを未割当に戻しました。"):"");
  }
  function click(id:string){
    const who=bySeat.get(id);
    if(mode==="exclude"){
      const off=excluded.includes(id);
      const next={...assigned};
      if(who)delete next[who];
      record({assigned:next,excluded:off?excluded.filter(x=>x!==id):[...excluded,id]},
        who?"この席の学生を未割当に戻しました。":"");
      if(id===start)setStart("");
    }else if(mode==="start"){
      setStart(id);setMode("move");tell("");
    }else if(active)place(selected,id);
    else if(who)choose(who);
    else tell("左の名簿で学生を選んでから、席を押してください。");
  }
  function bulk(random:boolean){
    const people=[...(scope==="all"?students:unassigned)];
    const columnStep = origin && origin.columnPosition > (columns + 1) / 2 ? -1 : 1;
    const order=[...available].sort((a,b)=>{
      const x=a.columnPosition-b.columnPosition,y=a.rowPosition-b.rowPosition;
      switch(direction){
        case "left":return y||-x;
        case "down":return columnStep*x||y;
        case "up":return columnStep*x||-y;
        default:return y||x;
      }
    });
    const first=origin?order.indexOf(origin):0;
    const targets=order.slice(first).concat(order.slice(0,first)).filter(s=>scope==="all"||!bySeat.has(s.seatId));
    if(!people.length||!targets.length){tell("対象の学生または使用できる席がありません。");return}
    if(people.length>targets.length){
      if(!confirm("席が"+(people.length-targets.length)+"席足りません。"+targets.length+"人を配置し、残りを未割当にしますか？"))return;
    }
    if(random) shuffle(people);
    const next:Record<string,string>=scope==="all"?{}:{...assigned};
    const placed=people.slice(0,targets.length);
    placed.forEach((s,i)=>{next[s.studentId]=targets[i].seatId});
    setMode("move");record({...value,assigned:next},placed.length+"人を"+(random?"ランダムに":"出席番号順に")+"配置しました。");
  }
  return <div className={css.editor}>
    {editable&&<fieldset className={css.controls} disabled={busy}>
      <div className={css.row}>
        <div className={css.modes}>
          {([["move","席を移動"],["exclude","使う席を選ぶ"],["start","開始席を指定"]] as const).map(([v,label])=>
            <button key={v} aria-pressed={mode===v} onClick={()=>{setMode(mode===v?"move":v);select("");tell("")}}>{label}</button>)}
        </div>
        <button className="secondary compact" disabled={!past.length} onClick={()=>{
          change(past[past.length-1]);setPast(past.slice(0,-1));select("");tell("");
        }}>元に戻す</button>
        {mode==="exclude"&&<button className="secondary compact" disabled={!excluded.length}
          onClick={()=>record({...value,excluded:[]})}>全席を使用</button>}
      </div>
      <div className={css.row}>
        <span>開始席　<b>{origin ? "指定済み" : "自動"}</b></span>
        <select aria-label="配置方向" value={direction} onChange={e=>setDirection(e.target.value)}>
          <option value="right">右へ →</option><option value="left">左へ ←</option>
          <option value="down">後ろへ ↓</option><option value="up">前へ ↑</option>
        </select>
        <select aria-label="一括配置の対象" value={scope} onChange={e=>setScope(e.target.value)}>
          <option value="all">全員を並べ直す</option><option value="free">未割当だけ</option>
        </select>
        <button onClick={()=>bulk(false)}>出席番号順</button>
        <button className="secondary" onClick={()=>bulk(true)}>ランダム</button>
      </div>
    </fieldset>}
    <div className={css.feedback} aria-live="polite">
      {editable&&(active?<><b>{active.displayName}</b> さんの移動先を選択
        {assigned[selected]&&<button className="secondary compact" disabled={busy} onClick={()=>remove(selected)}>席を外す</button>}
        <button className="secondary compact" onClick={()=>select("")}>選択解除</button></>:
        message||(mode==="exclude"?"席を押すと使用・不使用が切り替わります。着席中の学生は未割当に戻ります。":
          mode==="start"?"一括配置を始める席を押してください。最後の席まで進むと先頭に戻ります。":
          "名簿から席へドラッグ、または学生と席を順に選択。席同士も入れ替えられます。"))}
    </div>
    <div className={css.split}>
      <aside className={css.roster}>
        <h3>履修者 {students.length}人</h3>
        <input type="search" aria-label="名簿を検索" value={filter} placeholder="番号・氏名で検索" onChange={e=>setFilter(e.target.value)}/>
        <label className={css.check}><input type="checkbox" checked={onlyFree} onChange={e=>setOnlyFree(e.target.checked)}/>未割当のみ（{unassigned.length}人）</label>
        <div className={css.names}>
          {shown.map(student=>{
            const id=student.studentId;
            return <button key={id} disabled={busy||!editable} aria-pressed={selected===id}
              draggable={editable&&!busy} onDragStart={e=>{e.dataTransfer.setData(key,id);setMode("move");select(id);tell("")}}
              onDragEnd={()=>setOver("")} onClick={()=>choose(id)}>
              <span>{numberLabel(student)}</span><b>{student.displayName}</b>{!assigned[id] && <small>未割当</small>}
            </button>;
          })}
          {!shown.length&&<p>該当者なし</p>}
        </div>
      </aside>
      <div className={css.board}>
        <div className={css.summary}>使用 {available.length}席　／　配置済み {students.length-unassigned.length}人　／　未割当 {unassigned.length}人</div>
        <div className={css.scroller}>
          <div className={css.front}>スクリーン・教卓</div>
          <div className={css.grid} style={{gridTemplateColumns:"repeat("+columns+",minmax(86px,1fr))"}}>
            {seats.map(s=>{
              const id=s.seatId,person=roster.get(bySeat.get(id)??""),off=excluded.includes(id),fixed=!s.isActive&&!s.excluded;
              if(fixed)return <span key={id} aria-label="通路" style={{gridRow:s.rowPosition,gridColumn:s.columnPosition,minHeight:40}}/>;
              const chosen=person&&selected===person.studentId;
              const isStart=editable&&origin?.seatId===id;
              const seatLabel=off?"使用しない":person?numberLabel(person)+" "+person.displayName:"空席";
              return <button key={id} style={{gridRow:s.rowPosition,gridColumn:s.columnPosition}}
                data-seat={s.seatCode} data-tone={off?"off":person?"taken":"free"}
                aria-label={`前から${s.rowPosition}行目、左から${s.columnPosition}列目、${seatLabel}${isStart?"、開始席":""}`}
                data-highlight={over===id||chosen?"yes":undefined}
                disabled={!editable||busy||fixed||(off&&mode!=="exclude")}
                draggable={editable&&!busy&&!!person&&mode==="move"}
                onDragStart={e=>{if(person){e.dataTransfer.setData(key,person.studentId);select(person.studentId)}}}
                onDragOver={e=>{if(editable&&!busy&&!off&&!fixed&&e.dataTransfer.types.includes(key)){e.preventDefault();setOver(id)}}}
                onDragLeave={()=>setOver("")} onDragEnd={()=>setOver("")}
                onDrop={e=>{e.preventDefault();setOver("");place(e.dataTransfer.getData(key),id)}}
                onClick={()=>click(id)}>
                {isStart && <small>開始席</small>}
                <b>{seatLabel}</b>
                {!editable&&person&&<AttendanceBadge value={person.statusCode} late={person.isLate} early={person.isEarlyLeave}/>}
              </button>
            })}
          </div>
        </div>
      </div>
    </div>
  </div>;
}
