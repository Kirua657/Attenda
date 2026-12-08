CREATE TABLE correction_requests (
    request_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    attendance_id bigint NOT NULL REFERENCES attendances(attendance_id),
    submitted_by bigint NOT NULL REFERENCES users(user_id),
    submitted_at timestamptz NOT NULL,
    reason varchar(1000) NOT NULL,
    original_version integer NOT NULL,
    state varchar(10) NOT NULL DEFAULT 'PENDING' CHECK (state IN ('PENDING','APPROVED','RETURNED')),
    decided_by bigint REFERENCES users(user_id),
    decided_at timestamptz,
    response varchar(1000),
    CHECK ((state='PENDING' AND decided_by IS NULL AND decided_at IS NULL AND response IS NULL)
        OR (state<>'PENDING' AND decided_by IS NOT NULL AND decided_at IS NOT NULL AND response IS NOT NULL))
);
CREATE UNIQUE INDEX uq_correction_pending ON correction_requests(attendance_id) WHERE state='PENDING';
CREATE INDEX ix_correction_latest ON correction_requests(attendance_id, request_id DESC);
CREATE INDEX ix_open_lesson_ends ON lessons(ends_at) WHERE attendance_state='OPEN';
