-- Reporting indexes only. The V1/V2 tables, historical data and 141 columns stay intact.
CREATE INDEX ix_histories_attendance_changed ON attendance_histories(attendance_id,changed_at,history_id);
CREATE INDEX ix_lessons_course_day ON lessons(course_id,lesson_date,starts_at);
CREATE INDEX ix_attendances_student_lesson ON attendances(student_id,lesson_id);
CREATE INDEX ix_memberships_class_period ON class_memberships(class_id,valid_from,valid_until);
