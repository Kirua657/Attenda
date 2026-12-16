export type Role = "STUDENT" | "TEACHER" | "ADMIN";
export type AttendanceState = "NOT_STARTED" | "OPEN" | "CLOSED" | "FINALIZED";
export type StatusCode = "PENDING" | "PRESENT" | "ABSENT" | "APPROVED_ABSENCE" | "SPECIAL_ABSENCE";
export interface User { passwordChangeRequired: boolean; userId: string; displayName: string; role: Role; studentId: string | null; teacherId: string | null }
export interface Lesson {
  classroomName: string | null;
  awaitingTeacher: boolean; makeup?: boolean;
  lessonId: string; courseId: string; subjectName: string; className: string; lessonDate: string;
  periodNo: number | null; startsAt: string; endsAt: string; attendanceState: AttendanceState;
  executionStatus: "PLANNED" | "HELD" | "CANCELLED"; statusCode: StatusCode | null; isLate: boolean; isEarlyLeave: boolean;
  attendanceBaseAt: string | null; lateAfterAt: string; absentAfterAt: string | null; earlyLeaveBeforeAt: string | null;
  attendanceRuleNote: string | null; ruleSetByName: string | null; attendanceRuleSetAt: string | null; classroomId: string | null; seatLayoutVersion: number | null;
}
export interface RosterStudent {
  studentId: string; studentNo: string; displayName: string; attendanceId: string | null; statusCode: StatusCode | null;
  isLate: boolean; isEarlyLeave: boolean; registeredAt: string | null; leftAt: string | null; version: number; remarks: string | null; registrationMethod: string | null; attendanceNo: number | null;
  verification?: Verification | null;
}
export interface Verification {
  state: "NOT_CHECKED" | "UNAVAILABLE" | "CLEAR" | "REVIEW_REQUIRED" | "VERIFIED";
  reviewedAt: string | null;
  reviewerName: string | null;
  reviewReason: string | null;
}
export interface Roster { revision: string; lesson: Lesson; items: RosterStudent[] }
export interface Qr {
  lessonId: string; attendanceState: AttendanceState; qrPayload: string; expiresAt: string;
  validForMs: number; refreshAfterMs: number;
}
export interface Registration { subjectName: string; periodNo: number | null; attendanceId: string; lessonId: string; statusCode: StatusCode; isLate: boolean; registeredAt: string }
export interface OpenInput {
  expiresInSeconds: number; attendanceBaseAt?: string; lateAfterAt?: string; absentAfterAt?: string | null;
  earlyLeaveBeforeAt?: string | null; reason?: string;
}
export interface Correction { statusCode: StatusCode; isLate: boolean; isEarlyLeave: boolean; leftAt: string | null; reason: string; version: number; remarks: string | null }
