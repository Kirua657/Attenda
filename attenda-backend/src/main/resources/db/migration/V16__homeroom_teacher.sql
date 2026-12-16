-- クラスの担任（1クラス1人）。管理者が設定し、担任の教員はそのクラスの学生の出席を閲覧できる（訂正はできない）。
ALTER TABLE classes ADD COLUMN homeroom_teacher_id bigint REFERENCES teachers(teacher_id);
CREATE INDEX ix_classes_homeroom_teacher ON classes(homeroom_teacher_id);
