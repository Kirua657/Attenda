"use client";
import Link from "next/link";
import { useEffect, useState } from "react";
import { useRouter } from "next/navigation";
import { api, errorMessage } from "@/lib/api";
import type { HomeroomClass, HomeroomStudentRow, HomeroomTerm } from "@/types/homeroom";
import { tenths } from "./HomeroomStudentPage";
import styles from "./Homeroom.module.css";

/** 担任クラスの学生ごとの出席日数（閲覧のみ）。遅刻0.1・欠課0.3、0.9で欠席1日。学期ごとに数える。 */
export default function HomeroomPage({ initialClassId, initialTermId }: { initialClassId: string; initialTermId: string }) {
  const router = useRouter();
  const [classes, setClasses] = useState<HomeroomClass[]>([]), [terms, setTerms] = useState<HomeroomTerm[]>([]);
  const [classId, setClassId] = useState(initialClassId), [termId, setTermId] = useState(initialTermId);
  const [loaded, setLoaded] = useState(false), [loadError, setLoadError] = useState("");
  // 一覧の結果は、どのクラス・学期のものかを key で持つ（選び直したら古い結果は表示しない）。
  const key = classId && termId ? `${classId}/${termId}` : "";
  const [result, setResult] = useState<{ key: string; rows: HomeroomStudentRow[] | null; error: string }>({ key: "", rows: null, error: "" });
  const rows = result.key === key ? result.rows : null;
  const error = loadError || (result.key === key ? result.error : "");
  useEffect(() => {
    const c = new AbortController();
    api<{ classes: HomeroomClass[]; terms: HomeroomTerm[]; defaultTermId: string | null }>("/api/teacher/homeroom", { signal: c.signal }).then(r => {
      setClasses(r.classes); setTerms(r.terms); setLoaded(true);
      setClassId(v => r.classes.some(x => x.classId === v) ? v : r.classes[0]?.classId ?? "");
      setTermId(v => r.terms.some(x => x.termId === v) ? v : r.defaultTermId ?? "");
    }).catch(e => { if (!c.signal.aborted) setLoadError(errorMessage(e)); });
    return () => c.abort();
  }, []);
  useEffect(() => {
    if (!key) return;
    const c = new AbortController();
    router.replace(`/teacher/homeroom?classId=${classId}&termId=${termId}`, { scroll: false });
    api<{ items: HomeroomStudentRow[] }>(`/api/teacher/homeroom/classes/${classId}?termId=${termId}`, { signal: c.signal })
      .then(r => setResult({ key, rows: r.items, error: "" }))
      .catch(e => { if (!c.signal.aborted) setResult({ key, rows: null, error: errorMessage(e) }); });
    return () => c.abort();
  }, [key, classId, termId, router]);
  const current = classes.find(c => c.classId === classId);
  return <>
    <h1>担任クラスの出席</h1>
    <p className="muted">クラスの学生が受けた全科目の授業から出席日数を数えます。遅刻・遅刻扱いの早退は1回0.1、欠課は1コマ0.3として足し、0.9（欠課3コマ分）で欠席1日です。公認欠席は数えません。確定済みの授業だけが対象で、学期ごとに数え直します。この画面は閲覧のみです。</p>
    {loaded && classes.length === 0 && <p className="panel">担任として設定されているクラスがありません。担任の設定は管理者が行います。</p>}
    {classes.length > 0 && <div className={styles.pickers}>
      <label>クラス<select value={classId} onChange={e => setClassId(e.target.value)}>
        {classes.map(c => <option key={c.classId} value={c.classId}>{c.academicYear}年度 {c.className}{c.departmentName ? `（${c.departmentName}）` : ""}</option>)}
      </select></label>
      <label>学期<select value={termId} onChange={e => setTermId(e.target.value)}>
        {terms.length === 0 && <option value="">学期がありません</option>}
        {terms.map(t => <option key={t.termId} value={t.termId}>{t.academicYear}年度 {t.termName}（{t.startsOn}〜{t.endsOn}）</option>)}
      </select></label>
    </div>}
    {error && <p role="alert" className="error">{error}</p>}
    {current && rows && <section className="panel">
      <h2>{current.className} の学生（{rows.length}人）</h2>
      {rows.length === 0 ? <p className="muted">この学期にクラスに所属している学生がいません。</p> : <div className={styles.tableWrap}><table>
        <thead><tr><th>出席番号</th><th>学籍番号</th><th>氏名</th><th>授業日数</th><th>出席日数</th><th>欠席日数</th><th>累計</th><th>欠課</th><th>遅刻</th><th>早退</th><th>公認欠席</th><th></th></tr></thead>
        <tbody>{rows.map(s => <tr key={s.studentId} className={s.absenceDays > 0 ? styles.warnRow : undefined}>
          <td>{s.attendanceNo}</td><td>{s.studentNo}</td><td>{s.displayName}</td>
          <td>{s.lessonDays}日</td><td><strong>{s.attendanceDays}日</strong></td><td>{s.absenceDays}日</td>
          <td title="次の欠席1日まで">{tenths(s.points)}<small className="muted">（あと{tenths(9 - s.remainderPoints)}で1日）</small></td>
          <td>{s.absentPeriods}</td><td>{s.lateCount}</td><td>{s.earlyLeaveCount}</td><td>{s.approvedAbsencePeriods}</td>
          <td><Link className="button secondary compact" href={`/teacher/homeroom/students/${s.studentId}?termId=${termId}&classId=${classId}`}>詳細</Link></td>
        </tr>)}</tbody>
      </table></div>}
    </section>}
  </>;
}
