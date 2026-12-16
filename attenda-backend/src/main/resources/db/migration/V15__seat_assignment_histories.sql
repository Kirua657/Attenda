-- 授業開始後に学生が別の席に座ったときの席の移動履歴。出席記録（attendances）は変えずに席だけを移す。
-- from_seat_id が NULL は「未割当から着席」、to_seat_id が NULL は「入れ替えで席がなくなった」。
CREATE TABLE seat_assignment_histories (
    history_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    lesson_id bigint NOT NULL REFERENCES lessons(lesson_id) ON DELETE CASCADE,
    student_id bigint NOT NULL REFERENCES students(student_id),
    from_seat_id bigint REFERENCES seats(seat_id),
    to_seat_id bigint REFERENCES seats(seat_id),
    changed_by_user_id bigint NOT NULL REFERENCES users(user_id),
    changed_at timestamptz NOT NULL,
    reason varchar(200) NOT NULL
);
CREATE INDEX ix_seat_assignment_histories_lesson ON seat_assignment_histories(lesson_id);
