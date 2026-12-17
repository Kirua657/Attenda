"use client";
import { useEffect, useState } from "react";
import { api, errorMessage } from "@/lib/api";
import Link from "next/link";
import { today, time } from "@/lib/date";
import RegisterDownload from "@/components/teacher/RegisterDownload";
import type { Course, PageResult } from "@/types/reporting";
import AttendanceHistory from "@/components/common/AttendanceHistory";
import SummaryPanel from "@/components/common/SummaryPanel";
import styles from "./TeacherUi.module.css";
function Students({ courseId }: { courseId: string }) {
  const [items, setItems] = useState<{ studentId: string; studentNo: string; displayName: string }[]>([]), [student, setStudent] = useState(""), [error, setError] = useState("");
  useEffect(() => { const c = new AbortController(); api<{ items: typeof items }>(`/api/teacher/courses/${courseId}/students`, { signal: c.signal }).then(r => setItems(r.items)).catch(e => { if (!c.signal.aborted) setError(errorMessage(e)); }); return () => c.abort(); }, [courseId]);
  return <><label>集計する学生<select value={student} onChange={e => setStudent(e.target.value)}><option value="">学生を選択</option>{items.map(s => <option key={s.studentId} value={s.studentId}>{s.studentNo} {s.displayName}</option>)}</select></label>{error && <p role="alert" className="error">{error}</p>}{student && <SummaryPanel key={`${courseId}-${student}`} endpoint={`/api/teacher/courses/${courseId}/students/${student}/summary`} />}</>;
}
type LessonRow = {
  lessonId: string; lessonDate: string; periodNo: number | null; startsAt: string;
  subjectName: string; className: string; attendanceState: string; executionStatus: string;
  present: number; late: number; absent: number; excused: number; pending: number;
};
type Person = { studentId: string; studentNo: string; displayName: string };

function Lessons({ query }: { query: string }) {
  const [page, setPage] = useState(1);
  const [data, setData] = useState<PageResult<LessonRow>>();
  const [error, setError] = useState("");
  useEffect(() => {
    const c = new AbortController();
    api<PageResult<LessonRow>>(`/api/teacher/attendances/lessons?${query}&page=${page}`, {signal:c.signal})
      .then(setData).catch(e => { if (!c.signal.aborted) setError(errorMessage(e)); });
    return () => c.abort();
  }, [query,page]);
  if (error) return <p role="alert" className="error">{error}</p>;
  if (!data || data.page !== page) return <p aria-busy="true">授業を読み込んでいます…</p>;
  if (!data.total) return <p className="muted">この期間に該当する授業はありません。</p>;
  const pages = Math.ceil(data.total/data.pageSize);
  return <>
    <div className="section-heading">
      <h2>授業一覧 <small className="muted">{data.total}件</small></h2>
      {pages > 1 && <div className="actions">
        <button className="secondary compact" disabled={page===1} onClick={()=>setPage(page-1)}>前へ</button>
        <span>{page} / {pages}</span>
        <button className="secondary compact" disabled={page===pages} onClick={()=>setPage(page+1)}>次へ</button>
      </div>}
    </div>
    <div className="table-scroll"><table className={styles.lessonHistory}>
      <thead><tr>{["授業日・時限","科目","クラス","状態","出席","遅刻","欠課","公認・特別","未登録等","名簿"].map(h=><th key={h}>{h}</th>)}</tr></thead>
      <tbody>{data.items.map(r=>{
        const cancelled=r.executionStatus==="CANCELLED";
        const before=r.attendanceState==="NOT_STARTED";
        const status=cancelled?"休講":before?(r.lessonDate>today()?"授業予定":"未開始"):
          r.attendanceState==="FINALIZED"?"確定済み":r.attendanceState==="OPEN"?"受付中":"未確定";
        return <tr key={r.lessonId}>
          <td>{r.lessonDate.slice(5).replace("-","/")}　{r.periodNo ? r.periodNo+"限" : time(r.startsAt).slice(0,5)}</td>
          <td>{r.subjectName}</td><td>{r.className}</td><td><span className="badge">{status}</span></td>
          {[r.present,r.late,r.absent,r.excused,r.pending].map((count,i)=>
            <td key={i}>{cancelled||before?"—":count}</td>)}
          <td><Link href={`/teacher/lessons/${r.lessonId}`} aria-label={r.lessonDate+" "+r.subjectName+" "+(r.periodNo??"臨時")+"限の詳細"}>詳細</Link></td>
        </tr>;
      })}</tbody>
    </table></div>
    <p className="muted"><small>出席は遅刻を除く人数です。未登録等には教員確認中を含みます。詳細から名簿の確認・訂正ができます。</small></p>
    <RegisterDownload query={query}/>
  </>;
}

function StudentHistory({query}:{query:string}) {
  const [people,setPeople]=useState<Person[]>([]);
  const [student,setStudent]=useState("");
  const [error,setError]=useState("");
  useEffect(()=>{
    const c=new AbortController();
    api<{items:Person[]}>("/api/teacher/attendances/students",{signal:c.signal})
      .then(r=>setPeople(r.items)).catch(e=>{if(!c.signal.aborted)setError(errorMessage(e));});
    return ()=>c.abort();
  },[]);
  const params=new URLSearchParams(query);
  params.set("studentId",student);
  return <>
    <label className={styles.personPicker}>学生
      <select value={student} onChange={e=>setStudent(e.target.value)}>
        <option value="">学籍番号・氏名を選択</option>
        {people.map(p=><option key={p.studentId} value={p.studentId}>{p.studentNo}　{p.displayName}</option>)}
      </select>
    </label>
    {error && <p className="error" role="alert">{error}</p>}
    {student && <AttendanceHistory teacher key={params.toString()} fixedQuery={params.toString()}/>}
  </>;
}

function periodOptions(day:string) {
  const base=new Date(day+"T00:00:00Z");
  const year=base.getUTCFullYear(), month=base.getUTCMonth();
  const date=(m:number,d:number)=>new Date(Date.UTC(year,m,d)).toISOString().slice(0,10);
  const monday=base.getUTCDate()-(base.getUTCDay()+6)%7;
  return [
    {label:"今日",from:day,until:day},
    {label:"今週",from:date(month,monday),until:date(month,monday+6)},
    {label:"今月",from:date(month,1),until:date(month+1,0)},
    {label:"前月",from:date(month-1,1),until:date(month,0)},
  ];
}

function Records({courses,student}:{courses:Course[];student:boolean}) {
  const periods=periodOptions(today());
  const [period,setPeriod]=useState(periods[2]);
  const [course,setCourse]=useState("");
  const selected=courses.find(c=>c.courseId===course);
  const terms=new Map<string,Course>();
  for (const c of selected?[selected]:courses) terms.set(c.termStart+"/"+c.termEnd,c);
  const choices=[...periods,...Array.from(terms.values(),c=>({
    label:c.academicYear+"年度 "+c.termName+"（学期全体）",from:c.termStart,until:c.termEnd
  })),{label:"全期間",from:"",until:""},{label:"期間指定",from:"",until:""}];
  const params=new URLSearchParams();
  if(course) params.set("courseId",course);
  if(period.from) params.set("from",period.from);
  if(period.until) params.set("until",period.until);
  const query=params.toString();
  return <section id="records" className="panel">
    <div className={styles.historyFilters}>
      <label>担当科目<select name="courseId" value={course} onChange={e=>{
        setCourse(e.target.value);
        if(period.label.includes("学期全体")) setPeriod(periods[2]);
      }}>
        <option value="">すべての科目</option>
        {courses.map(c=><option key={c.courseId} value={c.courseId}>{c.subjectName} / {c.academicYear}年度 {c.termName} / {c.className}</option>)}
      </select></label>
      <label>期間<select name="period" value={period.label} onChange={e=>{
        const choice=choices.find(o=>o.label===e.target.value);
        if(choice) setPeriod(choice.label==="期間指定"?{...period,label:choice.label}:choice);
      }}>{choices.map(o=><option key={o.label}>{o.label}</option>)}</select></label>
      {period.label==="期間指定" ? <>
        <label>開始日<input type="date" name="from" value={period.from} onChange={e=>setPeriod({...period,from:e.target.value})}/></label>
        <label>最終日<input type="date" name="until" value={period.until} onChange={e=>setPeriod({...period,until:e.target.value})}/></label>
      </> : period.from && <span className="muted">{period.from.replaceAll("-","/")} 〜 {period.until.replaceAll("-","/")}</span>}
    </div>
    {period.until && period.from>period.until ? <p role="alert" className="error">開始日を最終日以前にしてください。</p> :
      student ? <StudentHistory query={query}/> : <Lessons key={query} query={query}/>}
  </section>;
}

export default function TeacherHistoryPage() {
  const [tab,setTab]=useState("授業別");
  const [courses, setCourses] = useState<Course[]>([]), [course, setCourse] = useState(""), [error, setError] = useState("");
  useEffect(() => { const c = new AbortController(); api<{ items: Course[] }>("/api/teacher/courses", { signal: c.signal }).then(r => setCourses(r.items)).catch(e => { if (!c.signal.aborted) setError(errorMessage(e)); }); return () => c.abort(); }, []);
  return <>
    <h1>出席履歴・集計</h1>
    <div className="faculty-tabs" role="group" aria-label="出席情報の切り替え">
      {["授業別","学生別","科目別集計"].map(label=>
        <button key={label} aria-pressed={tab===label} onClick={()=>setTab(label)}>{label}</button>)}
    </div>
    {error && <p role="alert" className="error">{error}</p>}
    {tab!=="科目別集計" && <Records courses={courses} student={tab==="学生別"}/>}
    <section id="totals" className="panel" hidden={tab!=="科目別集計"}>
      <h2>学生の科目別集計</h2>
      <div className={styles.reportPicker}>
        <label>担当科目<select value={course} onChange={e => setCourse(e.target.value)}>
          <option value="">科目を選択</option>
          {courses.map(c => <option key={c.courseId} value={c.courseId}>{c.subjectName} / {c.termName} / {c.className}</option>)}
        </select></label>
      </div>
      {course ? <Students key={course} courseId={course} /> : <p className="muted">担当科目を選ぶと、履修者ごとの出席率と欠課回数を確認できます。</p>}
    </section>

  </>;
}
