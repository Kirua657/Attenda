-- 要件v1.1の追加案を、この土台の実装基準として採用。学校規則の正式採用とは別。

ALTER TABLE lessons ADD COLUMN attendance_base_at timestamptz;

ALTER TABLE lessons ADD COLUMN early_leave_before_at timestamptz;

ALTER TABLE lessons ADD COLUMN attendance_rule_note varchar(255);

ALTER TABLE lessons ADD COLUMN attendance_rule_set_by_user_id bigint;

ALTER TABLE lessons ADD COLUMN attendance_rule_set_at timestamptz;

ALTER TABLE lessons ADD COLUMN cancellation_scope varchar(10);

ALTER TABLE lessons ADD COLUMN cancellation_note varchar(255);

ALTER TABLE lessons ADD COLUMN plan_treatment varchar(12) NOT NULL DEFAULT 'COUNT';

ALTER TABLE lessons ADD CONSTRAINT fk_lessons_rule_setter FOREIGN KEY (attendance_rule_set_by_user_id) REFERENCES users(user_id);

ALTER TABLE lessons ADD CONSTRAINT ck_lessons_scope CHECK (cancellation_scope IS NULL OR cancellation_scope IN ('SCHOOL','CLASS','LESSON'));

ALTER TABLE lessons ADD CONSTRAINT ck_lessons_plan CHECK (plan_treatment IN ('COUNT','REMOVE','REPLACE','UNDECIDED'));

ALTER TABLE lessons ADD CONSTRAINT ck_lessons_cancelled_plan CHECK (execution_status <> 'CANCELLED' OR plan_treatment <> 'COUNT');
