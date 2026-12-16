import type { Lesson, RosterStudent } from "./attendance";
export interface Course { termStart: string; termEnd: string; courseId: string; courseCode: string; subjectName: string; termName: string; academicYear: number; className: string; teacherName?: string; isActive: boolean }
export interface Summary {
  courseId: string; subjectName: string; termName: string; displayName: string; studentNo: string;
  plannedTotalPeriods: number; finalizedPeriods: number; effectivePeriods: number; plannedEffectivePeriods: number | null;
  presentCount: number; approvedAbsenceCount: number; specialAbsenceCount: number; rawAbsentCount: number;
  lateCount: number; earlyLeaveCount: number; lateRemainder: number; lateEquivalentCount?: number; earlyLeaveAbsenceCount?: number; convertedAbsentCount: number;
  currentRate: number | null; requiredNumerator: number; requiredDenominator: number; absenceBudget: number | null;
  remainingTargetPeriods: number | null; remainingFullAbsences: number | null; requiredAttendancePeriods: number | null;
  forecastState: string; calculationState: string; eligibility: string; belowRequiredRate: boolean; forecastAssumptions: string[];
}
export type RequestKind = "CORRECTION" | "APPROVED_ABSENCE" | "SPECIAL_ABSENCE";
export const requestLabels = { CORRECTION: "出席記録の訂正", APPROVED_ABSENCE: "公認欠席", SPECIAL_ABSENCE: "特別欠席" };
export interface ReviewRequest {
  requestKind: RequestKind;
  requestId: string; attendanceId: string; submittedAt: string; reason: string; originalVersion: number;
  lessonId: string; lessonDate: string; periodNo: number | null; subjectName: string;
  studentNo: string; displayName: string; version: number;
}
export interface HistoryItem extends RosterStudent {
  startsAt: string;
  requestState?: "PENDING" | "APPROVED" | "RETURNED" | null;
  requestKind?: RequestKind;
  requestResponse?: string | null; requestReason?: string | null; lessonId: string; courseId: string; subjectName: string; lessonDate: string; periodNo: number | null; attendanceState: string; executionStatus: string }
export interface PageResult<T> { items: T[]; total: number; page: number; pageSize: number }
export interface AuditEntry { historyId: string; reason: string; changedAt: string; changedByName: string; beforeValues: Record<string, string | number | boolean | null>; afterValues: Record<string, string | number | boolean | null> }
export interface Seat { excluded?: boolean; seatId: string; seatCode: string; rowPosition: number; columnPosition: number; isActive: boolean; studentId: string | null; student?: RosterStudent }
export interface SeatView { revision: string; lesson: Lesson; classroomName: string | null; usesSeats?: boolean; seats: Seat[]; unassigned: RosterStudent[] }
export type Value = string | number | boolean | null;
export interface AdminRow { id: string; label: string; etag: string; [key: string]: Value }
export interface AdminField { name: string; label: string; type: string; required: boolean; maxLength: number; min: number | null; max: number | null; reference: string | null; choices: string[]; defaultValue: Value; createOnly: boolean }
export interface AdminResource { name: string; label: string; fields: AdminField[] }
