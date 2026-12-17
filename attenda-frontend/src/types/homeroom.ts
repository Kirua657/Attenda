import type { AttendanceState, StatusCode } from "./attendance";
export interface HomeroomClass { classId: string; academicYear: number; className: string; grade: number; departmentName: string | null; majorName: string | null }
export interface HomeroomTerm { termId: string; academicYear: number; termName: string; startsOn: string; endsOn: string }
/** 出席日数（学期ごと）。points は 0.1 単位（遅刻1・欠課3、9で欠席1日）。 */
export interface DayCount {
  lessonDays: number; absenceDays: number; attendanceDays: number; points: number; remainderPoints: number;
  countedPeriods: number; presentPeriods: number; absentPeriods: number; lateCount: number; earlyLeaveCount: number;
  approvedAbsencePeriods: number; pendingPeriods: number;
}
export interface HomeroomStudentRow extends DayCount { studentId: string; attendanceNo: number; studentNo: string; displayName: string; studentState: string }
export interface HomeroomCourse {
  courseId: string; courseCode: string; subjectName: string; className: string; teacherName: string;
  finalizedPeriods: number; presentCount: number; rawAbsentCount: number; lateCount: number; earlyLeaveCount: number;
  approvedAbsenceCount: number; convertedAbsentCount: number; absenceLimit: number | null; remainingAbsences: number | null;
  currentRate: number | null; belowRequiredRate: boolean; plannedTotalPeriods: number; calculationState: string;
}
export interface HomeroomLesson {
  lessonId: string; lessonDate: string; periodNo: number | null; startsAt: string; endsAt: string; subjectName: string; courseCode: string;
  executionStatus: string; attendanceState: AttendanceState; statusCode: StatusCode | null; effectiveStatus: StatusCode | null; isLate: boolean; isEarlyLeave: boolean; leftAt: string | null;
}
