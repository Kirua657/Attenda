"use client";
import {useState} from "react";
import Link from "next/link";
import styles from "./AdminManager.module.css";
import board from "./Monthly.module.css";
import AdminOperations from "./AdminOperations";

const groups = [
  { title:"スケジュール", links:[
    ["monthly","時間割を作成・編集","月間 公開 Excel"],["lessons","日付ごとの授業を管理","休講 補講 教室変更 代講"],
    ["calendar-events","学校行事・休暇を設定","休日 祝日"],
  ]},
  { title:"授業と履修者", links:[
    ["courses","授業編成","担当 合同"],["course-students","授業に学生を追加","履修者 登録"],["seats","座席を割り当てる","座席表 配置"],["subjects","科目を管理","授業名"],
  ]},
  { title:"学生・教員・クラス", links:[
    ["students","学生","名簿 生徒 パスワード CSV"],["teachers","教員","名簿 先生 パスワード CSV"],["classes","クラス","学年 学科"],["class-memberships","クラス所属・出席番号","名簿"],
  ]},
  { title:"学期・教室などの基本設定", links:[
    ["academic-terms","学期","年度"],["periods","時限","時間"],["classrooms","教室","座席"],["subject-types","科目区分","実習"],["timetables","曜日別の標準時間割","週間"],
  ]},
];
const normalize = (s:string)=>s.normalize("NFKC").toLowerCase().trim();
export default function AdminHomePage() {
  const [query,setQuery]=useState("");
  const results=groups.map(group=>({...group,links:group.links.filter(([,label,keywords])=>
    normalize(query).split(/\s+/).every(word=>normalize([group.title,label,keywords].join(" ")).includes(word))
  )})).filter(group=>group.links.length);
  return <>
    <header className={styles.directoryTitle}>
      <h1>管理ホーム</h1>
      <input type="search" aria-label="管理メニューを検索" placeholder="管理メニューを検索　例：名簿、休講" value={query} onChange={e=>setQuery(e.target.value)}/>
    </header>
    <div className={styles.directory}>
      {results.map(group=><section key={group.title}><h2>{group.title}</h2>
        {group.links.map(([path,label])=>
          <Link key={path} href={"/admin/"+path}>{label}<span aria-hidden>›</span></Link>)}</section>)}
    </div>
    {!results.length && <p role="status">該当する管理メニューがありません。 <button className="secondary" onClick={()=>setQuery("")}>検索をクリア</button></p>}
    <AdminOperations />
    <details className={board.settings}>
      <summary>初めて設定するときの手順</summary>
      <ol>
        <li>学期、時限、クラスを登録します。本館・別館の教室と標準の座席配置は登録済みです。学校外などの教室だけ教室管理で追加します。</li>
        <li>教員と学生を登録し、所属クラスと出席番号を設定します。</li>
        <li>科目区分と科目を用意し、授業編成で担当教員と出席基準を指定します。</li>
        <li>授業に学生を追加します。合同授業は参加クラスの学生を同じ授業に登録します。</li>
        <li>月間時間割に授業を割り当て、公開後に座席を割り当てます。</li>
      </ol>
    </details>
  </>;
}
