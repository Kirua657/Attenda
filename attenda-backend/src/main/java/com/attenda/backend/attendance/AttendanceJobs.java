package com.attenda.backend.attendance;

import java.time.Clock;
import java.time.OffsetDateTime;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@EnableScheduling
public class AttendanceJobs {
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final AttendanceVerification verification;
    private final boolean checksEnabled;

    public AttendanceJobs(JdbcTemplate jdbc, Clock clock, AttendanceVerification verification,
            @Value("${attenda.guard.checks-enabled:true}") boolean checksEnabled) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.verification = verification;
        this.checksEnabled = checksEnabled;
    }

    @Scheduled(fixedDelayString = "${attenda.guard.check-delay-ms:3000}")
    public void checkRegistrations() {
        if (checksEnabled) verification.checkPending();
    }

    @Scheduled(fixedDelay = 5000)
    public void closeExpiredLessons() {
        OffsetDateTime instant = OffsetDateTime.now(clock);
        jdbc.update("""
            WITH ended AS (
                UPDATE lessons SET attendance_state='CLOSED'
                WHERE attendance_state='OPEN' AND ends_at<=?
                RETURNING lesson_id
            )
            UPDATE attendance_sessions SET closed_at=?
            WHERE closed_at IS NULL AND lesson_id IN (SELECT lesson_id FROM ended)
            """, instant, instant);
    }
}
