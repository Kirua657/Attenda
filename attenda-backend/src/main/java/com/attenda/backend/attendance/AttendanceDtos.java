package com.attenda.backend.attendance;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

public final class AttendanceDtos {
    private AttendanceDtos() {}
    public record Items<T>(List<T> items) {}
    public record Lesson(String lessonId, String courseId, String subjectName, String className, String classroomName, LocalDate lessonDate,
        Integer periodNo, OffsetDateTime startsAt, OffsetDateTime endsAt, String attendanceState, String executionStatus,
        String statusCode, boolean isLate, boolean isEarlyLeave,
        OffsetDateTime attendanceBaseAt, OffsetDateTime lateAfterAt, OffsetDateTime absentAfterAt, OffsetDateTime earlyLeaveBeforeAt,
        String attendanceRuleNote, String ruleSetByName, OffsetDateTime attendanceRuleSetAt, String classroomId, Integer seatLayoutVersion, boolean awaitingTeacher, boolean makeup) {}
    public record Student(String studentId, String studentNo, String displayName, String attendanceId, String statusCode,
        boolean isLate, boolean isEarlyLeave, OffsetDateTime registeredAt, OffsetDateTime leftAt, int version,
        String remarks, String registrationMethod, Integer attendanceNo, Verification verification) {}
    public record Verification(String state, OffsetDateTime reviewedAt, String reviewerName, String reviewReason) {}
    public record Roster(Lesson lesson, List<Student> items, String revision) {
        public Roster(Lesson lesson, List<Student> items) {
            this(lesson, items, AttendanceService.hash(lesson.lessonId() + ":" + items));
        }
    }
    public record OpenRequest(Integer expiresInSeconds, OffsetDateTime attendanceBaseAt, OffsetDateTime lateAfterAt,
        OffsetDateTime absentAfterAt, OffsetDateTime earlyLeaveBeforeAt, String reason) {}
    public record Qr(String lessonId, String attendanceState, String qrPayload, OffsetDateTime expiresAt,
        long validForMs, long refreshAfterMs) {}
    public record RegisterRequest(String qrToken) {}
    public record Registration(String attendanceId, String lessonId, String statusCode, boolean isLate, OffsetDateTime registeredAt, String subjectName, Integer periodNo) {}
    public record Correction(String statusCode, Boolean isLate, Boolean isEarlyLeave, OffsetDateTime leftAt, String reason, Integer version, String remarks) {}
}
