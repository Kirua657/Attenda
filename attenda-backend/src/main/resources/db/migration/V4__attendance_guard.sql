ALTER TABLE attendance_sessions ADD COLUMN display_nonce uuid;

CREATE TABLE attendance_verification_logs (
    verification_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    attendance_id bigint UNIQUE REFERENCES attendances(attendance_id),
    lesson_id bigint REFERENCES lessons(lesson_id),
    student_id bigint NOT NULL REFERENCES students(student_id),
    qr_session_id bigint REFERENCES attendance_sessions(session_id),
    attempted_at timestamptz NOT NULL,
    browser_hash varchar(64),
    result_code varchar(40) NOT NULL,
    check_state varchar(20)
        CHECK (check_state IN ('NOT_CHECKED', 'UNAVAILABLE', 'CLEAR', 'REVIEW_REQUIRED', 'VERIFIED')),
    checked_at timestamptz,
    reviewed_at timestamptz,
    reviewed_by_user_id bigint REFERENCES users(user_id),
    review_reason varchar(500),
    CHECK ((result_code = 'REGISTERED' AND attendance_id IS NOT NULL AND lesson_id IS NOT NULL
            AND qr_session_id IS NOT NULL AND check_state IS NOT NULL)
        OR (result_code <> 'REGISTERED' AND attendance_id IS NULL AND check_state IS NULL))
);

CREATE INDEX ix_verification_pending ON attendance_verification_logs (attempted_at, attendance_id)
    WHERE check_state = 'NOT_CHECKED';
CREATE INDEX ix_verification_lesson_browser ON attendance_verification_logs (lesson_id, browser_hash)
    WHERE attendance_id IS NOT NULL AND browser_hash IS NOT NULL;
