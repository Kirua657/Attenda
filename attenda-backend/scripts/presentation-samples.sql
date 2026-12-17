-- Run inside presentation-demo.sql after the original five subjects have been seeded.
DO $$
DECLARE
    base record;
    course_key bigint;
    subject_key bigint;
    lesson_key bigint;
    slot record;
    n integer := 0;
BEGIN
    IF current_database() !~ '^attenda_presentation(_[0-9]+)?$' THEN
        RAISE EXCEPTION 'Presentation DB only';
    END IF;
    SELECT c.class_id,c.term_id,c.teacher_id,t.user_id,term.starts_on,term.ends_on,l.classroom_id,l.seat_layout_version
    INTO STRICT base FROM courses c JOIN teachers t USING(teacher_id) JOIN users u USING(user_id)
    JOIN academic_terms term USING(term_id) JOIN lessons l ON l.course_id=c.course_id
    WHERE c.course_code='DEMO-SPRING-APP' AND u.login_id='presentation-teacher'
      AND l.classroom_id IS NOT NULL AND l.seat_layout_version IS NOT NULL
    ORDER BY l.lesson_date LIMIT 1;

    UPDATE students s SET student_no=(243153+right(u.login_id,2)::int)::text
    FROM users u WHERE s.user_id=u.user_id AND u.login_id ~ '^presentation-(0[1-9]|[12][0-9]|30)$'
      AND s.student_no='S3A1-'||right(u.login_id,2);
    UPDATE students s SET student_no='26310'||right(s.student_no,1)
    FROM users u WHERE s.user_id=u.user_id AND u.login_id IN ('student-a','student-b','student-c')
      AND s.student_no ~ '^DEV-S[123]$';
    UPDATE classes SET homeroom_teacher_id=base.teacher_id
    WHERE class_id=base.class_id AND homeroom_teacher_id IS NULL;

    IF NOT EXISTS (SELECT FROM courses WHERE course_code='DEMO-TESTING') THEN
        INSERT INTO subjects(subject_code,subject_name,subject_type_id,is_active)
        SELECT 'DEMO-TESTING','ソフトウェアテストとデプロイメント',subject_type_id,true
        FROM subject_types WHERE type_name='演習' RETURNING subject_id INTO STRICT subject_key;
        INSERT INTO courses(course_code,subject_id,term_id,class_id,teacher_id,planned_total_periods,
            required_numerator,required_denominator,late_conversion_count,early_conversion_count,is_active)
        VALUES ('DEMO-TESTING',subject_key,base.term_id,base.class_id,base.teacher_id,12,2,3,3,3,true)
        RETURNING course_id INTO course_key;
        INSERT INTO course_students(course_id,student_id,valid_from,valid_until,assignment_source)
        SELECT course_key,cs.student_id,cs.valid_from,cs.valid_until,'CLASS'
        FROM course_students cs JOIN courses c USING(course_id) JOIN students s USING(student_id)
        JOIN users u USING(user_id) WHERE c.course_code='DEMO-SPRING-APP' AND u.login_id ~ '^presentation-(0[1-9]|[12][0-9]|30)$';

        -- Pick six free mornings within this term; avoid existing teacher, class and room bookings.
        FOR slot IN
            WITH mornings AS (
                SELECT base.starts_on+i AS dt FROM generate_series(0,least(current_date-1,base.ends_on)-base.starts_on) i
                WHERE extract(isodow FROM base.starts_on+i) BETWEEN 1 AND 5
                  AND to_char(base.starts_on+i,'MMDD') BETWEEN '0107' AND '1218'
                  AND to_char(base.starts_on+i,'MM')<>'08'
                  AND NOT EXISTS (SELECT FROM lessons l JOIN courses c USING(course_id)
                    WHERE l.lesson_date=base.starts_on+i AND l.period_no IN (1,2)
                    AND (l.teacher_id=base.teacher_id OR c.class_id=base.class_id OR l.classroom_id=base.classroom_id))
                ORDER BY dt DESC LIMIT 6
            )
            SELECT dt,p.period_no,dt+p.start_time AS st,dt+p.end_time AS en
            FROM mornings CROSS JOIN periods p WHERE p.period_no IN (1,2) ORDER BY dt,p.period_no
        LOOP
            n:=n+1;
            INSERT INTO lessons(course_id,teacher_id,classroom_id,seat_layout_version,period_no,lesson_date,
                starts_at,ends_at,delivery_mode,execution_status,attendance_state,is_makeup,late_after_at,
                attendance_base_at,finalized_at,finalized_by_user_id,plan_treatment)
            VALUES(course_key,base.teacher_id,base.classroom_id,base.seat_layout_version,slot.period_no,slot.dt,
                slot.st,slot.en,'NORMAL','HELD','FINALIZED',false,slot.st,slot.st,slot.en,base.user_id,'COUNT')
            RETURNING lesson_id INTO lesson_key;
            WITH outcomes AS (
                SELECT cs.student_id, CASE
                    WHEN m.attendance_no=1 AND n IN (2,6) THEN 'LATE'
                    WHEN m.attendance_no=1 AND n=9 THEN 'EARLY'
                    WHEN m.attendance_no=1 AND n=4 THEN 'APPROVED_ABSENCE'
                    WHEN m.attendance_no=2 AND n<=5 THEN 'ABSENT'
                    WHEN m.attendance_no=3 AND n<=4 THEN 'ABSENT'
                    WHEN m.attendance_no<=4 THEN 'PRESENT'
                    WHEN (m.attendance_no+n)%13=0 THEN 'ABSENT'
                    WHEN (m.attendance_no+n)%17=0 THEN 'EARLY'
                    WHEN (m.attendance_no+n)%11=0 THEN 'LATE'
                    ELSE 'PRESENT' END AS result
                FROM course_students cs JOIN class_memberships m USING(student_id)
                WHERE cs.course_id=course_key AND m.class_id=base.class_id AND cs.valid_from<=slot.dt
                  AND (cs.valid_until IS NULL OR cs.valid_until>slot.dt) AND m.valid_from<=slot.dt
                  AND (m.valid_until IS NULL OR m.valid_until>slot.dt)
            )
            INSERT INTO attendances(lesson_id,student_id,status_code,is_late,is_early_leave,registered_at,left_at,registration_method,updated_at)
            SELECT lesson_key,student_id,CASE WHEN result IN ('LATE','EARLY') THEN 'PRESENT' ELSE result END,
                result='LATE',result='EARLY',
                CASE WHEN result='LATE' THEN slot.st+interval '10 minutes' WHEN result IN ('PRESENT','EARLY') THEN slot.st END,
                CASE WHEN result='EARLY' THEN slot.en-interval '15 minutes' END,'MANUAL',slot.en FROM outcomes;

            INSERT INTO seat_assignments(lesson_id,student_id,seat_id)
            SELECT lesson_key,a.student_id,s.seat_id FROM attendances a JOIN class_memberships m USING(student_id)
            JOIN (SELECT seat_id,row_number() OVER(ORDER BY row_position,column_position,seat_id) AS seq
                  FROM seats WHERE classroom_id=base.classroom_id AND layout_version=base.seat_layout_version AND is_active) s
              ON s.seq=m.attendance_no
            WHERE a.lesson_id=lesson_key AND m.class_id=base.class_id AND m.valid_from<=slot.dt
              AND (m.valid_until IS NULL OR m.valid_until>slot.dt);
        END LOOP;
        IF n<>12 THEN RAISE EXCEPTION 'Not enough free mornings'; END IF;
    END IF;

    WITH notices AS (
        INSERT INTO announcements(sender_id,audience,priority,title,body,created_at,publish_at,client_key)
        VALUES
        (base.user_id,'S3A1','IMPORTANT','卒業研究の中間レビュー','次回の卒業研究では、各班で動作デモを行います。進捗と今後の課題を3分で説明できるようにしてください。',now(),now(),'5b95d5dd-2b99-4474-834d-10d57f759da1'),
        (base.user_id,'S3A1','NORMAL','テスト演習の振り返り','テスト仕様書と実施結果を見直し、再現手順と修正後の確認結果を班内で共有してください。',now()-interval '1 day',now()-interval '1 day','5b95d5dd-2b99-4474-834d-10d57f759da2')
        ON CONFLICT(sender_id,client_key) DO NOTHING RETURNING notice_id
    )
    INSERT INTO announcement_recipients(notice_id,user_id)
    SELECT notices.notice_id,s.user_id FROM notices CROSS JOIN students s JOIN course_students cs USING(student_id)
      JOIN courses c USING(course_id) WHERE c.course_code='DEMO-TESTING';
END
$$;
