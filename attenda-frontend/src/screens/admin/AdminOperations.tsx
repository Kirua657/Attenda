"use client";
import Link from "next/link";
import {useEffect,useState} from "react";
import {api,errorMessage} from "@/lib/api";
import {allRows} from "@/lib/admin-api";
import type {AdminRow} from "@/types/reporting";
import board from "./Monthly.module.css";

type Report = {
  issues:{resource:string;issue:string;label:string}[];
  activity:{activityId:string;recordedAt:string;displayName:string;operation:string;resourceLabel:string;targetId:string}[];
};
type Member={membershipId:string;studentId:string;studentNo:string;attendanceNo:number;displayName:string};

export default function AdminOperations(){
  const [report,setReport]=useState<Report>();
  const [classes,setClasses]=useState<AdminRow[]>([]);
  const [source,setSource]=useState(""),[target,setTarget]=useState("");
  const [members,setMembers]=useState<Member[]>([]),[selected,setSelected]=useState<string[]>([]);
  const [error,setError]=useState(""),[notice,setNotice]=useState(""),[busy,setBusy]=useState(false);
  const [revision,setRevision]=useState(0);
  const current=classes.find(c=>c.id===source);
  const next=classes.filter(c=>c.academicYear===Number(current?.academicYear)+1&&c.grade===Number(current?.grade)+1);
  const destination=next.find(c=>c.id===target);
  useEffect(()=>{
    const controller=new AbortController(),signal=controller.signal;
    Promise.all([api<Report>("/api/admin/operations/report",{signal}),allRows("classes",signal)])
      .then(([result,rows])=>{setReport(result);setClasses(rows.filter(c=>c.isActive));})
      .catch(e=>{if(!signal.aborted)setError(errorMessage(e));});
    return ()=>controller.abort();
  },[revision]);
  useEffect(()=>{
    if(!source)return;
    const controller=new AbortController(),signal=controller.signal;
    api<Member[]>("/api/admin/operations/candidates/"+source,{signal})
      .then(rows=>{if(!signal.aborted)setMembers(rows);}).catch(e=>{if(!signal.aborted)setError(errorMessage(e));});
    return ()=>controller.abort();
  },[source]);
  async function promote(){
    if(!destination||!selected.length||!confirm(current?.label+" → "+destination.label+" に"+selected.length+"人を進級させますか？"))return;
    setBusy(true);setError("");setNotice("");
    try{
      const chosen=members.filter(m=>selected.includes(m.membershipId)).map(({membershipId,studentId,attendanceNo})=>({membershipId,studentId,attendanceNo}));
      const result=await api<{count:number}>("/api/admin/operations/promote",{method:"POST",body:{source,target,year:destination.academicYear,members:chosen}});
      setNotice(result.count+"人の所属を更新しました。次に新年度の履修者を設定してください。");
      setSource("");setTarget("");setMembers([]);setSelected([]);setRevision(r=>r+1);
    }catch(e){setError(errorMessage(e));}finally{setBusy(false);}
  }
  return <>
    {error&&<p role="alert" className="error">{error}</p>}
    {notice&&<p role="status" className="notice">{notice}</p>}
    <details className={board.settings}>
      <summary>登録状況と操作履歴{report&&report.issues.length>0?"　要確認 "+report.issues.length+"件":""}</summary>
      {report&&<>
        {report.issues.length===0?<p>教室・予定時限数・履修者の登録漏れはありません。</p>:
          <ul>{report.issues.map((issue,i)=><li key={i}><Link href={"/admin/"+issue.resource}>{issue.issue}　{issue.label}</Link></li>)}</ul>}
        <h3>マスター・授業の登録と変更（直近50件）</h3>
        {!report.activity.length&&<p>記録開始後の操作はまだありません。</p>}
        <ul>{report.activity.map(a=><li key={a.activityId}>{new Date(a.recordedAt).toLocaleString("ja-JP",{timeZone:"Asia/Tokyo"})}　{a.displayName}　{a.resourceLabel} #{a.targetId}　{a.operation}</li>)}</ul>
      </>}
    </details>
    <details className={board.settings}>
      <summary>年度更新・進級</summary>
      <p>先に<Link href="/admin/classes">翌年度のクラス</Link>を作成してください。4月1日から選んだ学生の所属を切り替え、出席番号を引き継ぎます。過去の所属と出欠は残ります。履修登録は別途必要です。</p>
      <fieldset disabled={busy}>
        <label>現在の所属<select value={source} onChange={e=>{setSource(e.target.value);setTarget("");setMembers([]);setSelected([]);setError("");setNotice("");}}>
          <option value="">クラスを選択</option>{classes.map(c=><option key={c.id} value={c.id}>{c.label}</option>)}</select></label>
        {current&&<label>進級先<select value={target} onChange={e=>setTarget(e.target.value)}>
          <option value="">{next.length?"翌年度のクラスを選択":"進級先のクラスがありません"}</option>{next.map(c=><option key={c.id} value={c.id}>{c.label}</option>)}</select></label>}
        {destination&&<>{!members.length&&<p>進級候補がありません。翌年度の所属がある学生は除きます。</p>}
          {members.map(m=><label className="check" key={m.membershipId}><input type="checkbox" checked={selected.includes(m.membershipId)} onChange={e=>setSelected(e.target.checked?[...selected,m.membershipId]:selected.filter(id=>id!==m.membershipId))}/>{m.attendanceNo}　{m.studentNo}　{m.displayName}</label>)}
          <button disabled={!selected.length} onClick={promote}>選択した{selected.length}人の進級を確認</button></>}
      </fieldset>
    </details>
  </>;
}
