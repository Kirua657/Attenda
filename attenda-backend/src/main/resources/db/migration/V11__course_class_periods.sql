-- One lesson and attendance roster can serve several class timetables.
CREATE VIEW course_class_periods AS
SELECT c.course_id, c.class_id, daterange(NULL, NULL, '[)') AS active_days
FROM courses c
UNION ALL
SELECT cs.course_id, m.class_id,
       daterange(cs.valid_from, cs.valid_until, '[)') * daterange(m.valid_from, m.valid_until, '[)')
FROM course_students cs
JOIN class_memberships m ON m.student_id = cs.student_id
JOIN courses c ON c.course_id = cs.course_id
WHERE m.class_id <> c.class_id
  AND daterange(cs.valid_from, cs.valid_until, '[)') && daterange(m.valid_from, m.valid_until, '[)');
