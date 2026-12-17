"use client";
import { useEffect, useState } from "react";
import { api, errorMessage } from "@/lib/api";
import type { Roster, RosterStudent } from "@/types/attendance";
import type { SeatView } from "@/types/reporting";
import { AttendanceBadge } from "@/components/common/StatusBadge";
import styles from "./SeatBoard.module.css";
function seatTone(student: RosterStudent) {
  switch (student.statusCode) {
    case "PRESENT": return student.isLate || student.isEarlyLeave ? styles.adjusted : styles.present;
    case "ABSENT": return styles.absent;
    case "APPROVED_ABSENCE":
    case "SPECIAL_ABSENCE": return styles.excused;
    default: return styles.pending;
  }
}

export default function SeatBoard({ roster, onSelect, disabled = false }: {
  roster: Roster;
  onSelect: (student: RosterStudent) => void;
  disabled?: boolean;
}) {
  const [highlight,setHighlight]=useState(false);
  const [data, setData] = useState<SeatView | null>(null), [error, setError] = useState("");
  useEffect(() => { const c = new AbortController(); api<SeatView>(`/api/teacher/lessons/${roster.lesson.lessonId}/seats`, { signal: c.signal }).then(r => { setData(r); setError(""); }).catch(e => { if (!c.signal.aborted) setError(errorMessage(e)); }); return () => c.abort(); }, [roster]);
  if (error) return <p role="alert" className="error">{error}</p>;
  if (!data) return <p aria-busy="true">座席表を取得しています…</p>;
  const columns = Math.max(1, ...data.seats.map(seat => seat.columnPosition));
  const rosterById = new Map(roster.items.map(student => [student.studentId, student]));
  const seats = data.seats.map(seat => ({
    ...seat,
    student: seat.student ? rosterById.get(seat.student.studentId) ?? seat.student : null,
  }));
  const needsAttention = (student: RosterStudent) =>
    student.statusCode === null || student.statusCode === "PENDING" || student.verification?.state === "REVIEW_REQUIRED";
  const attentionCount = seats.filter(({student}) => student && needsAttention(student)).length;
  const canHighlight = attentionCount > 0 && seats.some(({student}) => student && !needsAttention(student));
  return <>
    <div className={styles.heading}>
      <h3>{data.classroomName ? `${data.classroomName} 座席表` : "座席表"}</h3>
      {canHighlight && <button className="secondary compact" aria-pressed={highlight} onClick={()=>setHighlight(!highlight)}>
        {highlight ? "全席を通常表示" : `未登録・要確認を強調（${attentionCount}人）`}
      </button>}
    </div>
    {data.seats.length === 0 ? <p>この授業に座席配置が設定されていません。</p> :
      <div className={styles.scroll} tabIndex={0} role="region" aria-label="教室の座席配置">
        <div className={styles.board} style={{ gridTemplateColumns: `repeat(${columns}, minmax(5.2rem, 1fr))` }}>
          <div className={styles.front}>教卓・スクリーン</div>
          {seats.map(seat => {
            const { student } = seat;
            const review = student?.verification?.state === "REVIEW_REQUIRED";
            const dim = highlight && canHighlight && student && !needsAttention(student);
            const className = `${styles.seat} ${student ? seatTone(student) : styles.empty} ${dim ? styles.faded : ""}`;
            const position = { gridRow: seat.rowPosition + 1, gridColumn: seat.columnPosition };
            if(!seat.isActive&&!seat.excluded)return <span key={seat.seatId} aria-label="通路" style={{...position,minHeight:40}}/>;
            const content = <>
              <strong title={seat.seatCode}>
                {student?.attendanceNo!=null && <span className={styles.code}>{String(student.attendanceNo).padStart(2,"0")}</span>}
                {student?.displayName ?? (seat.isActive ? "空席" : "使用しない席")}
              </strong>
              {student && <AttendanceBadge value={student.statusCode} late={student.isLate} early={student.isEarlyLeave} />}
              {review && <strong className={styles.review}>要確認</strong>}
            </>;
            return student?.attendanceId ? (
              <button key={seat.seatId} type="button" className={className} style={position}
                onClick={() => onSelect(student)} disabled={disabled}
                aria-label={`${student.attendanceNo!=null?student.attendanceNo+"番 ":""}${student.displayName}さんの${review ? "本人確認" : "出席を訂正"}`}>{content}</button>
            ) : <div key={seat.seatId} className={className} style={position}>{content}</div>;
          })}
        </div>
      </div>}
    {data.unassigned.length > 0 && <details className={styles.unassigned}>
      <summary>座席未割当 {data.unassigned.length}人</summary>
      <ul>{data.unassigned.map(item => {
        const student = rosterById.get(item.studentId) ?? item;
        const review = student.verification?.state === "REVIEW_REQUIRED";
        return <li key={student.studentId}>
        <span>{student.attendanceNo ?? "—"} {student.displayName}</span>
        <AttendanceBadge value={student.statusCode} late={student.isLate} early={student.isEarlyLeave} />
        {student.attendanceId && <button className="secondary compact" disabled={disabled}
          onClick={() => onSelect(student)}>{review ? "要確認" : "訂正"}</button>}
      </li>; })}</ul>
    </details>}
  </>;
}
