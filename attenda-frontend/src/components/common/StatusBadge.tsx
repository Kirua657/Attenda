import type { AttendanceState, StatusCode } from "@/types/attendance";
export const stateLabels: Record<AttendanceState, string> = { NOT_STARTED: "未開始", OPEN: "受付中", CLOSED: "受付終了", FINALIZED: "確定済み" };
const statuses: Record<StatusCode, string> = { PENDING: "未登録・未確認", PRESENT: "出席", ABSENT: "欠課", APPROVED_ABSENCE: "公認欠席", SPECIAL_ABSENCE: "特別欠席" };
export function StateBadge({ value }: { value: AttendanceState }) { return <span className={`badge state-${value}`}>{stateLabels[value]}</span>; }
export function AttendanceBadge({ value, late = false, early = false }: { value: StatusCode | null; late?: boolean; early?: boolean }) {
  const adjusted = late || early ? " status-adjusted" : "";
  if (value === "ABSENT" && early) return <span className="badge status-ABSENT">欠課（早退）</span>;
  const label = value === "PRESENT" && early
    ? (late ? "遅刻・早退（1回）" : "早退（遅刻扱い）")
    : `${value ? statuses[value] : "未登録"}${late ? "・遅刻" : ""}`;
  return <span className={`badge status-${value ?? "PENDING"}${adjusted}`}>{label}</span>;
}
