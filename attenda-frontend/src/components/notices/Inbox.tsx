"use client";
import Link from "next/link";
import { useEffect, useState } from "react";
import { api, errorMessage } from "@/lib/api";
import styles from "./Notices.module.css";

export type Notice = {
  noticeId: string; priority: string; title: string; body: string; publishAt: string; sender: string; readAt: string | null;
};
export const levels: Record<string,string> = { NORMAL: "通常", IMPORTANT: "重要", URGENT: "緊急" };
export const displayDate = (value: string) => new Date(value).toLocaleString("ja-JP", {
  timeZone:"Asia/Tokyo", month:"numeric",day:"numeric",hour:"2-digit",minute:"2-digit",
});

export function useInbox() {
  const [items, setItems] = useState<Notice[]>();
  const [error, setError] = useState("");
  useEffect(() => {
    const ctrl = new AbortController();
    let loading = false;
    async function refresh() {
      if (loading || document.hidden) return;
      loading = true;
      try {
        const result = await api<Notice[]>("/api/notices", { signal:ctrl.signal });
        if (!ctrl.signal.aborted) { setItems(result); setError(""); }
      } catch (e) {
        if (!ctrl.signal.aborted) setError(errorMessage(e));
      } finally { loading = false; }
    }
    void refresh();
    const timer = window.setInterval(refresh,30000);
    document.addEventListener("visibilitychange", refresh);
    return () => { ctrl.abort(); clearInterval(timer); document.removeEventListener("visibilitychange",refresh); };
  },[]);
  async function mark(item:Notice) {
    if (item.readAt) return;
    try {
      const result=await api<{readAt:string}>("/api/notices/"+item.noticeId+"/read",{method:"POST"});
      setItems(old=>old?.map(row=>row.noticeId===item.noticeId?{...row,readAt:result.readAt}:row));
    } catch(e) { setError(errorMessage(e)); }
  }
  return {items, error, mark, unread:items?.filter(n=>!n.readAt).length ?? 0};
}

export function Inbox({inbox, compact=false}:{inbox:ReturnType<typeof useInbox>; compact?:boolean}) {
  const {items,error,mark,unread}=inbox;
  const visible = compact ? items?.filter(n=>!n.readAt).slice(0,3) : items;
  const [opened,setOpened]=useState<string[]>([]);
  const rows = compact ? items?.filter(n=>opened.includes(n.noticeId) || visible?.includes(n)) : items;
  return <div className={styles.inbox}>
    {error && <p role="alert">お知らせを取得できません。{error}</p>}
    {!compact && !error && !items && <p>読み込み中…</p>}
    {!compact && items?.length===0 && <p>届いたお知らせはありません。</p>}
    {rows?.map(item=><details key={item.noticeId} onToggle={e=>{
      if(e.currentTarget.open){
        if(compact)setOpened(old=>old.includes(item.noticeId)?old:[...old,item.noticeId]);
        void mark(item);
      } else if(compact) setOpened(old=>old.filter(id=>id!==item.noticeId));
    }}>
      <summary>
        {!item.readAt && <b className={styles.unread}>未読</b>}
        {item.priority!=="NORMAL" && <b className={styles.flag}>{levels[item.priority]}</b>}
        {item.title}
        <small>{item.sender}　{displayDate(item.publishAt)}</small>
      </summary>
      <p className={styles.body}>{item.body}</p>
    </details>)}
    {compact && <Link className={styles.more} href="/notices">すべてのお知らせ{unread>0 ? "（未読"+unread+"件）":""} ›</Link>}
  </div>;
}
