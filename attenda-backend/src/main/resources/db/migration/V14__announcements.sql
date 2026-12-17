CREATE TABLE announcements (
    notice_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    sender_id bigint NOT NULL REFERENCES users(user_id),
    audience varchar(300) NOT NULL,
    priority varchar(10) NOT NULL CHECK (priority IN ('NORMAL','IMPORTANT','URGENT')),
    title varchar(100) NOT NULL,
    body text NOT NULL,
    created_at timestamptz NOT NULL,
    publish_at timestamptz NOT NULL,
    withdrawn_at timestamptz,
    automatic boolean NOT NULL DEFAULT false,
    client_key uuid,
    UNIQUE(sender_id,client_key)
);
CREATE TABLE announcement_recipients (
    notice_id bigint NOT NULL REFERENCES announcements(notice_id) ON DELETE CASCADE,
    user_id bigint NOT NULL REFERENCES users(user_id),
    read_at timestamptz,
    PRIMARY KEY(notice_id,user_id)
);
CREATE INDEX announcement_inbox ON announcement_recipients(user_id,notice_id);
CREATE INDEX announcement_sent ON announcements(sender_id,created_at DESC);
