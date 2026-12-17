"use client";
import { useEffect, useState } from "react";
import { api, errorMessage } from "@/lib/api";
import type { Summary } from "@/types/reporting";
import styles from "@/components/student/StudentUi.module.css";
const states: Record<string, string> = { READY: "設定された出席基準での見込み", FORECAST_DISABLED: "見込みは非表示設定です", RULES_UNCONFIRMED: "学校規則の採用待ち", PLAN_INCOMPLETE: "学期全体の予定が不足", PLAN_UNDECIDED: "休講の取扱いが未決", MAKEUP_UNRESOLVED: "補講の対応が未確定", TARGET_UNCONFIRMED: "対象期間・確定記録の確認が必要", PAST_NOT_FINALIZED: "過去の授業に未確定あり" };
function StudentSummary({ data }: { data: Summary }) {
  const rate = data.currentRate;
  const counters = [
    ["出席", data.presentCount], ["遅刻", data.lateCount],
    ["早退", data.earlyLeaveCount], ["欠課", data.rawAbsentCount],
  ] as const;
  return <>
    <section className={styles.detailCard} aria-label="現在の出席率">
      <h2>{data.subjectName}</h2>
        <p className={styles.meta}>{data.termName}　出席率（暫定）</p>
        <p className={`${styles.rate} ${rate === null ? styles.rateUnknown : data.belowRequiredRate ? styles.rateLow : ""}`}>
          {rate === null ? "未集計" : `${rate.toFixed(1)}%`}
        </p>
        {rate !== null && <progress aria-label="現在の出席率" max={100} value={rate}
          style={{ width: "100%", accentColor: data.belowRequiredRate ? "var(--student-red)" : "var(--student-green)" }} />}
        <p className={styles.meta}>集計対象 {data.effectivePeriods}時限 ／ 必要率 {data.requiredNumerator}/{data.requiredDenominator}</p>
        {data.belowRequiredRate && <p className={styles.rateLow}>現在の出席率が必要率を下回っています。</p>}
      <dl className={styles.counters}>
        {counters.map(([label, count]) => <div key={label}><dt>{label}</dt><dd>{count}回</dd></div>)}
      </dl>
    </section>
    <section className={styles.forecast} aria-label="追加欠課の見込み">
      <p>追加で欠課できる時限数（見込み）</p>
      <strong>{data.remainingFullAbsences === null ? "確認中" : `${data.remainingFullAbsences}時限`}</strong>
      <p>{states[data.forecastState] ?? "確認が必要です"}</p>
    </section>
    <details className={`${styles.card} ${styles.details}`}>
      <summary>集計の内訳と条件</summary>
      <p>設定された出席基準に基づく参考値です。受験資格は未確定です。</p>
      <ul>
        <li>確定した授業 {data.finalizedPeriods}時限 ／ 予定 {data.plannedTotalPeriods}時限</li>
        <li>公認欠席 {data.approvedAbsenceCount}回 ／ 特別欠席 {data.specialAbsenceCount}回</li>
        <li>換算後の欠課 {data.convertedAbsentCount}時限相当</li>
        {data.lateEquivalentCount !== undefined && <li>遅刻扱いは合計{data.lateEquivalentCount}回（未換算{data.lateRemainder}回）</li>}
        {data.earlyLeaveAbsenceCount !== undefined && <li>早退による欠課 {data.earlyLeaveAbsenceCount}時限</li>}
        <li>欠課上限からの余裕 {data.absenceBudget === null ? "確認中" : `${data.absenceBudget}時限`}</li>
        <li>残りの対象授業 {data.remainingTargetPeriods === null ? "確認中" : `${data.remainingTargetPeriods}時限`}</li>
        {data.forecastAssumptions.map(assumption => <li key={assumption}>{assumption}</li>)}
      </ul>
    </details>
  </>;
}

export default function SummaryPanel({ endpoint, student = false }: { endpoint: string; student?: boolean }) {
  const [data, setData] = useState<Summary | null>(null), [error, setError] = useState("");
  useEffect(() => { const c = new AbortController(); api<Summary>(endpoint, { signal: c.signal }).then(r => { setData(r); setError(""); }).catch(e => { if (!c.signal.aborted) setError(errorMessage(e)); }); return () => c.abort(); }, [endpoint]);
  if (error) return <p role="alert" className="error">{error}</p>;
  if (!data) return <p aria-busy="true">出席状況を集計しています…</p>;
  if (student) return <StudentSummary data={data} />;
  const value = (n: number | null) => n === null ? "確認中" : `${n}時限`;
  return <section className="panel"><h2>{data.subjectName}の出席状況</h2><p className="muted">{data.termName} / {data.displayName}</p>
    <p className="notice">設定された出席基準に基づく参考値です。最終受験資格は未確定です。</p>
    <div className="stats"><div><span>現在の出席率</span><strong>{data.currentRate === null ? "未集計" : `${data.currentRate.toFixed(1)}%`}</strong><small>確定した実施分 {data.effectivePeriods}時限</small></div><div><span>必要出席率</span><strong>{data.requiredNumerator}/{data.requiredDenominator}</strong></div><div><span>追加欠課可能時限数</span><strong>{value(data.remainingFullAbsences)}</strong></div></div>
    <p>出席 {data.presentCount}回　遅刻 {data.lateCount}回　早退 {data.earlyLeaveCount}回　欠課 {data.rawAbsentCount}回</p>
    {data.belowRequiredRate && <p className="notice faculty-warning">途中経過では必要率を下回っています。最終的な受験可否を示すものではありません。</p>}
    <details><summary>集計の内訳を見る</summary>
    <div className="table-scroll"><table style={{whiteSpace:"normal"}}><tbody>
      <tr><th>実施済み授業数 / 集計対象数</th><td>{data.finalizedPeriods} / {data.effectivePeriods}</td></tr>
      <tr><th>出席 / 元の欠課</th><td>{data.presentCount} / {data.rawAbsentCount}</td></tr>
      <tr><th>公認欠席 / 特別欠席</th><td>{data.approvedAbsenceCount} / {data.specialAbsenceCount}</td></tr>
      <tr><th>遅刻 / 早退の記録</th><td>{data.lateCount}回 / {data.earlyLeaveCount}回</td></tr>
      {data.lateEquivalentCount !== undefined &&
        <tr><th>遅刻扱い / 未換算</th><td>{data.lateEquivalentCount}回 / {data.lateRemainder}回</td></tr>}
      {data.earlyLeaveAbsenceCount !== undefined &&
        <tr><th>早退による欠課</th><td>{data.earlyLeaveAbsenceCount}時限</td></tr>}
      <tr><th>換算後の欠課</th><td>{data.convertedAbsentCount}時限相当</td></tr>
      <tr><th>予定総数 / 個人の予定有効数</th><td>{data.plannedTotalPeriods} / {value(data.plannedEffectivePeriods)}</td></tr>
      <tr><th>欠課上限までの残り</th><td>{value(data.absenceBudget)}</td></tr>
      <tr><th>残りの授業数</th><td>{value(data.remainingTargetPeriods)}{data.remainingTargetPeriods === 0 && "（残り対象授業なし）"}</td></tr>
    </tbody></table></div></details>
    <p><strong>見込みの状態：</strong>{states[data.forecastState] ?? "確認が必要です"}</p>
    <details><summary>計算の前提を確認する</summary><ul>{data.forecastAssumptions.map(s => <li key={s}>{s}</li>)}</ul><p>追加可能時限数は、欠課余裕と残り授業数の小さい方です。端数のある遅刻・早退が増えると変わります。</p></details>
  </section>;
}
