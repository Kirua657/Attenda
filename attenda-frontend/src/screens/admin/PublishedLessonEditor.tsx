"use client";
import { useEffect, useState } from "react";
import { api, errorMessage } from "@/lib/api";
import { allRows } from "@/lib/admin-api";
import type { AdminResource, AdminRow } from "@/types/reporting";
import { RecordForm } from "./AdminManager";

export type LessonDestination = { date: string; period: { number: number; start: string; end: string } };

export default function PublishedLessonEditor({ id, destination, close, saved }: {
  id: string; destination?: LessonDestination; close: () => void; saved: () => void;
}) {
  const [form,setForm]=useState<{resource:AdminResource;row:AdminRow;options:Record<string,AdminRow[]>}>();
  const [error,setError]=useState("");
  useEffect(()=>{
    const controller=new AbortController();
    const signal=controller.signal;
    async function load(){
      const [meta,row]=await Promise.all([
        api<{items:AdminResource[]}>("/api/admin/resources",{signal}),
        api<AdminRow>("/api/admin/lessons/"+id,{signal}),
      ]);
      const resource=meta.items.find(r=>r.name==="lessons");
      if(!resource)throw new Error("実施授業の設定を取得できませんでした。");
      if(row.attendanceState!=="NOT_STARTED")throw new Error("受付開始後の授業は変更できません。");
      const refs=new Set(resource.fields.flatMap(f=>f.reference?[f.reference]:[]));
      const entries=await Promise.all([...refs].map(async name=>[name,await allRows(name,signal)] as const));
      if(!signal.aborted)setForm({resource,row,options:Object.fromEntries(entries)});
    }
    load().catch(e=>{if(!signal.aborted)setError(errorMessage(e))});
    return ()=>controller.abort();
  },[id]);
  if (form) {
    const initialValues = destination && {
      lessonDate: destination.date,
      periodNo: String(destination.period.number),
      startsAt: destination.date + "T" + destination.period.start,
      endsAt: destination.date + "T" + destination.period.end,
    };
    return <RecordForm {...form} initialValues={initialValues} onCancel={close} onSaved={saved} />;
  }
  return <p role="status">{error||"授業を読み込んでいます…"} <button className="secondary" onClick={close}>閉じる</button></p>;
}
