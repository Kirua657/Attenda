"use client";
import Link from "next/link";
import { useEffect, useState } from "react";
import AppShell from "@/components/common/AppShell";
import { useAuth } from "@/components/common/AuthProvider";
import { api, errorMessage } from "@/lib/api";
import { Inbox, levels, displayDate, useInbox, type Notice } from "@/components/notices/Inbox";
import styles from "@/components/notices/Notices.module.css";

const kinds: Record<string,string> = {
  COURSE:"授業", CLASS:"クラス", STUDENT:"学生個人", DEPARTMENT:"学科", GRADE:"学年", ALL:"全学生", TEACHERS:"全教員",
};
type Target = { kind:string; key:string; label:string; size:number };
type Sent = Notice & { audience:string; reads:number; size:number; withdrawnAt:string|null; scheduled:boolean };
type Preview = {label:string; size:number; revision:string; clientKey:string};
const initial = {kind:"COURSE", key:"", title:"", body:"", priority:"NORMAL", schedule:""};

function Composer({userId,admin,done}:{userId:string;admin:boolean;done:(message:string)=>void}) {
  const storageKey="attenda.notice.draft."+userId;
  const [form,setForm]=useState(()=>{
    try { return { ...initial, ...JSON.parse(sessionStorage.getItem(storageKey)??"{}") } as typeof initial; }
    catch { return initial; }
  });
  const [targets,setTargets]=useState<Target[]>();
  const [preview,setPreview]=useState<Preview>();
  const [busy,setBusy]=useState(false);
  const [status,setStatus]=useState("");
  const [error,setError]=useState("");
  useEffect(()=>{
    const ctrl=new AbortController();
    api<Target[]>("/api/notices/targets",{signal:ctrl.signal}).then(setTargets)
      .catch(e=>{if(!ctrl.signal.aborted)setError(errorMessage(e));});
    return ()=>ctrl.abort();
  },[]);
  const choices=targets?.filter(t=>t.kind===form.kind)??[];
  const selected=choices.find(t=>t.key===form.key);
  function change(patch:Partial<typeof initial>) {
    setForm({...form,...patch});setStatus("");setError("");setPreview(undefined);
  }
  const payload={kind:form.kind,key:form.key,title:form.title,body:form.body,priority:form.priority,publishAt:form.schedule?form.schedule+":00+09:00":null};
  function save() {
    try { sessionStorage.setItem(storageKey,JSON.stringify(form));setStatus("このタブに下書きを保存しました。"); }
    catch { setError("下書きを保存できませんでした。"); }
  }
  async function confirm() {
    setBusy(true);setError("");setStatus("");
    try {
      if(payload.publishAt && Date.parse(payload.publishAt)<=Date.now()) throw new Error("予約日時を未来に設定してください。");
      const result=await api<Preview>("/api/notices/preview",{method:"POST",body:payload});
      const bytes=crypto.getRandomValues(new Uint8Array(16));
      setPreview({...result,clientKey:Array.from(bytes,b=>b.toString(16).padStart(2,"0")).join("").replace(/^(........)(....)(....)(....)(............)$/,"$1-$2-$3-$4-$5")});
    } catch(e) { setError(errorMessage(e)); } finally { setBusy(false); }
  }
  async function send() {
    if(!preview || busy)return;
    setBusy(true);setError("");
    try {
      await api("/api/notices",{method:"POST",body:{...payload,revision:preview.revision,clientKey:preview.clientKey}});
      try { sessionStorage.removeItem(storageKey); } catch { /* Storage is optional. */ }
      done(preview.size+"人へのお知らせを"+(form.schedule?"予約":"送信")+"しました。");
    } catch(e) {setError(errorMessage(e));} finally {setBusy(false);}
  }
  return <section className={styles.composer}>
    {preview ? <>
      <h2>送信内容の確認</h2>
      <p className={styles.scope}>{preview.label}　<strong>{preview.size}人</strong></p>
      <p>{levels[form.priority]}　{form.schedule?form.schedule.replace("T"," ")+"（日本時間）に配信":"今すぐ配信"}</p>
      <h3>{form.title}</h3>
      <p className={styles.body}>{form.body}</p>
      <p>宛先は{form.schedule?"予約":"送信"}時点で確定します。</p>
      <div className="actions">
        <button disabled={busy} className="secondary" onClick={()=>setPreview(undefined)}>編集に戻る</button>
        <button disabled={busy} onClick={()=>void send()}>{form.schedule?"配信を予約する":"送信する"}</button>
      </div>
    </> : <form onSubmit={e=>{e.preventDefault();void confirm();}}>
      <h2>お知らせを作成</h2>
      {!admin && <p className="muted">担当授業の履修者に送れます。クラスを指定すると、そのクラスの担当学生だけに届きます。</p>}
      <div className={styles.fields}>
        <label>送信範囲<select value={form.kind} onChange={e=>change({kind:e.target.value,key:""})}>
          {Object.entries(kinds).filter(([kind])=>admin||["COURSE","CLASS","STUDENT"].includes(kind))
            .map(([kind,label])=><option key={kind} value={kind}>{label}</option>)}
        </select></label>
        <label>宛先<select required value={form.key} onChange={e=>change({key:e.target.value})}>
          <option value="">{!targets?"読み込み中…":choices.length?"選択してください":"対象がありません"}</option>
          {choices.map(t=><option key={t.key} value={t.key}>{t.label}（{t.size}人）</option>)}
        </select></label>
      </div>
      <label>タイトル<input required maxLength={100} value={form.title} onChange={e=>change({title:e.target.value})}/></label>
      <label>本文<textarea rows={5} required maxLength={2000} value={form.body} onChange={e=>change({body:e.target.value})}/></label>
      <div className={styles.fields}>
        <label>重要度<select value={form.priority} onChange={e=>change({priority:e.target.value})}>
          {Object.entries(levels).map(([id,label])=><option key={id} value={id}>{label}</option>)}
        </select></label>
        <label>予約日時（日本時間・空欄で即時）<input type="datetime-local" value={form.schedule} onChange={e=>change({schedule:e.target.value})}/></label>
      </div>
      <div className="actions">
        <button type="button" className="secondary" onClick={save}>下書き保存</button>
        <button disabled={busy||!selected||!form.title.trim()||!form.body.trim()}>送信内容を確認</button>
      </div>
    </form>}
    {error && <p role="alert" className="error">{error}</p>}
    {status && <p role="status">{status}</p>}
  </section>;
}

function EmptyMailbox({sent=false}:{sent?:boolean}) {
  return <div className="faculty-empty" role="status">
    <svg width="40" height="40" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.5" strokeLinejoin="round" aria-hidden>
      <rect x="2" y="5" width="20" height="14" rx="2"/><path d="m3 6 9 7 9-7"/>
    </svg>
    <h2>{sent?"送信履歴はありません":"届いたお知らせはありません"}</h2>
    <p>{sent?"送信したお知らせや配信予約、既読人数をここで確認できます。":"学校からのお知らせが届くと、ここに表示されます。"}</p>
  </div>;
}

function History({teacher}:{teacher:boolean}) {
  const [items,setItems]=useState<Sent[]>();
  const [error,setError]=useState("");
  useEffect(()=>{
    const ctrl=new AbortController();
    api<Sent[]>("/api/notices/sent",{signal:ctrl.signal}).then(setItems)
      .catch(e=>{if(!ctrl.signal.aborted)setError(errorMessage(e));});
    return ()=>ctrl.abort();
  },[]);
  async function withdraw(item:Sent) {
    if(!window.confirm("「"+item.title+"」の配信を取り消しますか？ 既に読まれた内容は回収できません。"))return;
    try {
      await api("/api/notices/"+item.noticeId+"/withdraw",{method:"POST"});
      setItems(old=>old?.map(n=>n===item?{...n,withdrawnAt:new Date().toISOString()}:n));
    } catch(e){setError(errorMessage(e));}
  }
  return <section className={styles.inbox}>
    {error && <p role="alert">{error}</p>}
    {!items && !error && <p>読み込み中…</p>}
    {items?.length===0 && (teacher ? <EmptyMailbox sent/> : <p>送信履歴はありません。</p>)}
    {items?.map(n=><details key={n.noticeId}>
      <summary>{n.title}<small>{n.withdrawnAt?"取り消し済み":n.scheduled?"予約中":"配信済み"}　{displayDate(n.publishAt)}　{n.audience}　既読 {n.reads} / {n.size}人</small></summary>
      <p className={styles.body}>{n.body}</p>
      {!n.withdrawnAt && <button className="secondary" onClick={()=>void withdraw(n)}>配信を取り消す</button>}
    </details>)}
  </section>;
}

function Notices() {
  const {user}=useAuth();
  const inbox=useInbox();
  const [tab,setTab]=useState(user?.role==="ADMIN"?"compose":"inbox");
  const [status,setStatus]=useState("");
  if(!user)return null;
  const student=user.role==="STUDENT";
  const teacher=user.role==="TEACHER";
  function choose(key:string){setTab(key);setStatus("");}
  return <>
    {student && <Link className={styles.more} href="/student">‹ ホームに戻る</Link>}
    {teacher ? <>
      <div className="faculty-title">
        <h1>お知らせ</h1>
        {tab!=="compose" && <button onClick={()=>choose("compose")}><span aria-hidden>＋</span>新規作成</button>}
      </div>
      <div className="faculty-tabs" role="group" aria-label="お知らせの切り替え">
        <button aria-pressed={tab==="inbox"} onClick={()=>choose("inbox")}>受信箱{inbox.unread>0 && " ("+inbox.unread+")"}</button>
        <button aria-pressed={tab==="sent"} onClick={()=>choose("sent")}>送信履歴</button>
      </div>
    </> : <h1>お知らせ</h1>}
    {!student && !teacher && <div className={styles.tabs}>
      {Object.entries({compose:"新規作成",sent:"送信履歴"}).map(([key,label])=>
        <button key={key} aria-pressed={tab===key} onClick={()=>{setTab(key);setStatus("");}}>{label}</button>)}
    </div>}
    {status && <p role="status">{status}</p>}
    {tab==="inbox" && (teacher && !inbox.error && inbox.items?.length===0 ? <EmptyMailbox/> : <Inbox inbox={inbox}/>)}
    {tab==="compose" && <Composer userId={user.userId} admin={user.role==="ADMIN"} done={s=>{setStatus(s);setTab("sent");}}/>}
    {tab==="sent" && <History teacher={teacher}/>}
  </>;
}

export default function NoticePage() {
  return <AppShell roles={["ADMIN","TEACHER","STUDENT"]}><Notices/></AppShell>;
}
