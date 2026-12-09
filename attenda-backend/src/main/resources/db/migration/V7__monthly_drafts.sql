-- Only pending additions live here. Published sessions use the existing lessons table.
CREATE TABLE monthly_drafts (
    class_id bigint NOT NULL REFERENCES classes(class_id),
    month_start date NOT NULL CHECK (extract(day from month_start)=1),
    revision integer NOT NULL DEFAULT 0,
    slots jsonb NOT NULL DEFAULT '[]' CHECK (jsonb_typeof(slots)='array'),
    updated_by bigint NOT NULL REFERENCES users(user_id),
    updated_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (class_id, month_start)
);
