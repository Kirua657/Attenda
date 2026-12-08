ALTER TABLE users ADD COLUMN credential_version bigint NOT NULL DEFAULT 0;
ALTER TABLE users ADD COLUMN password_change_required boolean NOT NULL DEFAULT false;
ALTER TABLE users ADD COLUMN temporary_password_until timestamptz;
CREATE TABLE password_events (
    event_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    target_id bigint NOT NULL REFERENCES users(user_id),
    actor_id bigint NOT NULL REFERENCES users(user_id),
    action varchar(10) NOT NULL CHECK (action IN ('CHANGE','RESET')),
    changed_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP
);
