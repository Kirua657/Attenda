"use client";
import { useEffect, useState } from "react";
import { api, errorMessage } from "@/lib/api";
import { today } from "@/lib/date";
import styles from "@/components/student/StudentUi.module.css";
import type { Lesson } from "@/screens/admin/monthly-types";

export default function StudentMonth(){
  const [month,setMonth]=useState(()=>today().slice(0,7));
  const [rows,setRows]=useState<Lesson[]>();
  const [error,setError]=useState("");
  useEffect(()=>{
    const c=new AbortController();
    if(month) api<Lesson[]>("/api/student/monthly?month="+month,{signal:c.signal})
      .then(items=>{if(!c.signal.aborted)setRows(items)})
      .catch(e=>{if(!c.signal.aborted)setError(errorMessage(e))});
    return ()=>c.abort();
  },[month]);
  return <>

    <h1>月間時間割</h1>
    <label>表示月<input type="month" value={month} onChange={e=>{
      if(e.target.value && e.target.value!==month){setMonth(e.target.value);setRows(undefined);setError("")}
    }}/></label>
    {error?<p role="alert">{error}</p>:!rows?<p>読み込み中…</p>:!rows.length?<p>公開された授業はありません。</p>:
      <div className={styles.stack}>{Array.from(new Set(rows.map(r=>r.date))).map(date=>
        <section key={date} className={styles.card}>
          <h2>{new Date(date+"T12:00:00").toLocaleDateString("ja-JP",{month:"long",day:"numeric",weekday:"short"})}</h2>
          {rows.filter(r=>r.date===date).map(r=><p key={r.lessonId}>
            <strong>{r.cancelled?"【休講】":r.isMakeup?"【補講】":""}{r.period?r.period+"限":"臨時"}　{r.subjectName}</strong><br/>
            {r.start}〜{r.finish} ／ {r.online?"Web":r.room??"教室未定"} ／ {r.teacher}
          </p>)}
        </section>)}</div>}
  </>;
}
