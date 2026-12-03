package com.attenda.backend.attendance;

import java.time.Clock;
import java.time.OffsetDateTime;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.attenda.backend.auth.BrowserIdentity;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(name = "attenda.guard.checks-enabled", matchIfMissing = true)
class AttendanceVerificationScheduling {}

@Service
public class AttendanceVerification {
    private final JdbcTemplate jdbc;
    private final Clock clock;

    public AttendanceVerification(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public void recordRejected(long studentId, String token, String cookie, String code) {
        String tokenHash = token != null && token.matches("[A-Za-z0-9_-]{43}") ? AttendanceService.hash(token) : null;
        jdbc.update("""
            INSERT INTO attendance_verification_logs (lesson_id, student_id, qr_session_id, attempted_at, browser_hash, result_code)
            SELECT session.lesson_id, ?, session.session_id, ?, ?, ?
            FROM (VALUES (1)) AS attempt(n)
            LEFT JOIN attendance_sessions session ON session.token_hash = ?
            """, studentId, OffsetDateTime.now(clock), browserHash(cookie), code, tokenHash);
    }

    static String browserHash(String cookie) {
        String id = BrowserIdentity.valid(cookie);
        return id == null ? null : AttendanceService.hash(id);
    }

    void recordRegistration(long attendanceId, long lessonId, long studentId, long sessionId,
                            OffsetDateTime receivedAt, String cookie) {
        jdbc.update("""
            INSERT INTO attendance_verification_logs
                (attendance_id, lesson_id, student_id, qr_session_id, attempted_at, browser_hash, result_code, check_state)
            VALUES (?, ?, ?, ?, ?, ?, 'REGISTERED', 'NOT_CHECKED')
            """, attendanceId, lessonId, studentId, sessionId, receivedAt, browserHash(cookie));
    }

    @Scheduled(fixedDelayString = "${attenda.guard.check-delay-ms:3000}")
    @Transactional
    public void checkPending() {
        // 複数プロセスが同じDBを使用する場合も、判定バッチは同時に実行しない。
        if (!Boolean.TRUE.equals(jdbc.queryForObject(
            "SELECT pg_try_advisory_xact_lock(47472, 1)", Boolean.class))) return;
        jdbc.update("""
            WITH pending AS (
                SELECT attendance_id, lesson_id, browser_hash
                FROM attendance_verification_logs
                WHERE check_state = 'NOT_CHECKED'
                ORDER BY attempted_at, attendance_id
                LIMIT 100
            ), affected AS (
                SELECT v.attendance_id, v.browser_hash IS NOT NULL AS has_browser, EXISTS (
                    SELECT 1 FROM attendance_verification_logs other
                    WHERE other.lesson_id = v.lesson_id AND other.browser_hash = v.browser_hash
                      AND other.attendance_id IS NOT NULL AND other.student_id <> v.student_id
                ) AS needs_review
                FROM attendance_verification_logs v
                WHERE v.check_state IN ('NOT_CHECKED', 'CLEAR')
                  AND EXISTS (
                    SELECT 1 FROM pending p WHERE p.attendance_id = v.attendance_id
                       OR (p.lesson_id = v.lesson_id AND p.browser_hash = v.browser_hash)
                  )
            )
            UPDATE attendance_verification_logs v
            SET check_state = CASE WHEN affected.needs_review THEN 'REVIEW_REQUIRED'
                WHEN affected.has_browser THEN 'CLEAR' ELSE 'UNAVAILABLE' END,
                checked_at = ?
            FROM affected WHERE v.attendance_id = affected.attendance_id
              AND v.check_state IN ('NOT_CHECKED', 'CLEAR')
              AND (v.check_state = 'NOT_CHECKED' OR affected.needs_review)
            """, OffsetDateTime.now(clock));
    }
}
