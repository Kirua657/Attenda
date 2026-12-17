ALTER TABLE correction_requests ADD COLUMN request_kind varchar(20) NOT NULL DEFAULT 'CORRECTION'
    CHECK (request_kind IN ('CORRECTION','APPROVED_ABSENCE','SPECIAL_ABSENCE'));
CREATE TABLE admin_activity (
    activity_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    actor_id bigint NOT NULL REFERENCES users(user_id),
    recorded_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    resource_label varchar(80) NOT NULL,
    target_id bigint NOT NULL,
    operation varchar(20) NOT NULL
);
