\set ON_ERROR_STOP on
\encoding UTF8
-- 実在の学生データを使わない発表用サンプル。専用DBでdev起動した後にpsqlから実行する。
BEGIN;
SET LOCAL TIME ZONE 'Asia/Tokyo';
DO $$
DECLARE
    demo_password_hash varchar(255);
    demo_today date := (CURRENT_TIMESTAMP AT TIME ZONE 'Asia/Tokyo')::date;
    -- 実演用の2限は投入直後から開始。学校時刻で再現する場合は fixed を指定。
    live_demo boolean := current_setting('attenda.demo_mode', true) IS DISTINCT FROM 'fixed';
    demo_year integer := extract(year FROM demo_today - interval '3 months');
    demo_teacher_user bigint;
    demo_teacher bigint;
    demo_term bigint;
    demo_class bigint;
    demo_room bigint;
    lecture_type bigint;
    demo_subject bigint;
    demo_course bigint;
    demo_lesson bigint;
    closed_qr bigint;
    plan record;
    demo_layout integer;
    exercise_type bigint;
    winter_start date := make_date(demo_year, 12, 19);
    winter_end date := make_date(demo_year + 1, 1, 6);
    weekday integer := least(5, extract(isodow FROM demo_today)::int);
    item record;
    meeting record;
BEGIN
    IF current_database() !~ '^attenda_presentation(_[0-9]+)?$' THEN
        RAISE EXCEPTION 'Use a dedicated attenda_presentation database.';
    END IF;

    PERFORM pg_advisory_xact_lock(47472, 2);
    IF EXISTS (SELECT 1 FROM courses WHERE course_code = 'DEMO-WEB') THEN
        IF (SELECT count(*) FROM courses WHERE course_code IN
            ('DEMO-WEB','DEMO-DB','DEMO-NET','DEMO-SPRING-APP','DEMO-PRESENT-SKILLS')) <> 5 THEN
            RAISE EXCEPTION 'Older presentation fixtures exist. Use a new empty attenda_presentation_<digits> database.';
        END IF;
        RAISE NOTICE 'Base courses already exist. Keeping attendance records.';
        RETURN;
    END IF;

    SELECT password_hash INTO demo_password_hash
    FROM users WHERE login_id = 'teacher-demo' AND role = 'TEACHER';
    SELECT subject_type_id INTO lecture_type FROM subject_types WHERE type_name = '講義';
    IF demo_password_hash IS NULL OR lecture_type IS NULL THEN
        RAISE EXCEPTION 'Start Attenda with the dev profile in this database first.';
    END IF;

    INSERT INTO academic_terms (academic_year, term_name, starts_on, ends_on)
    VALUES (demo_year, '後期', demo_today - 100, demo_today + 100)
    RETURNING term_id INTO demo_term;

    INSERT INTO classes (academic_year, class_name, grade, department_name, major_name, is_active)
    VALUES (demo_year, 'S3A1', 3, '情報エキスパート学科', 'システム＆AIエンジニア専攻', true) RETURNING class_id INTO demo_class;

    INSERT INTO users (login_id, password_hash, display_name, role, is_active, created_at, updated_at)
    VALUES ('presentation-teacher', demo_password_hash, '井上 真理', 'TEACHER', true, now(), now())
    RETURNING user_id INTO demo_teacher_user;
    INSERT INTO teachers (user_id, teacher_code, is_active)
    VALUES (demo_teacher_user, 'DEMO-TEACHER', true) RETURNING teacher_id INTO demo_teacher;

    WITH fictional_people (number, display_name) AS (
        VALUES
            (1,'小林 葵'), (2,'佐々木 蓮'), (3,'中村 陽菜'), (4,'山口 颯太'), (5,'松本 美月'),
            (6,'橋本 悠人'), (7,'池田 凛'), (8,'石井 直樹'), (9,'高橋 柚希'), (10,'前田 玲奈'),
            (11,'渡辺 陽斗'), (12,'藤田 紬'), (13,'伊藤 遥'), (14,'岡田 颯'), (15,'森川 結衣'),
            (16,'清水 蒼太'), (17,'長谷川 彩乃'), (18,'斎藤 涼'), (19,'阿部 さくら'), (20,'吉田 悠真'),
            (21,'鈴木 杏'), (22,'田中 大和'), (23,'石田 美咲'), (24,'井上 瑛太'), (25,'加藤 千尋'),
            (26,'山本 透'), (27,'小川 咲良'), (28,'端山 直人'), (29,'坂本 ひなた'), (30,'青木 真央')
    ), student_accounts AS (
        INSERT INTO users (login_id, password_hash, display_name, role, is_active, created_at, updated_at)
        SELECT 'presentation-' || lpad(number::text, 2, '0'), demo_password_hash, display_name, 'STUDENT', true, now(), now()
        FROM fictional_people
        RETURNING user_id, login_id
    ), demo_students AS (
        INSERT INTO students (user_id, student_no, student_state)
        SELECT user_id, 'S3A1-' || right(login_id, 2), 'ENROLLED' FROM student_accounts
        RETURNING student_id, student_no
    )
    INSERT INTO class_memberships (student_id, class_id, attendance_no, valid_from)
    SELECT student_id, demo_class, right(student_no, 2)::smallint, demo_today - 100
    FROM demo_students;

    SELECT classroom_id, current_layout_version INTO STRICT demo_room, demo_layout
    FROM classrooms WHERE classroom_name = '本館503' AND uses_seats;
    IF (SELECT count(*) FROM seats WHERE classroom_id=demo_room AND layout_version=demo_layout AND is_active) < 30 THEN
        RAISE EXCEPTION 'Room 503 requires at least 30 active seats.';
    END IF;
    INSERT INTO calendar_events(event_name,class_id,starts_on,ends_on,no_classes)
    VALUES ('冬期休暇',demo_class,winter_start,winter_end,true);
    INSERT INTO subject_types(type_name,required_numerator,required_denominator)
    VALUES ('演習',2,3) ON CONFLICT(type_name) DO NOTHING;
    SELECT subject_type_id INTO STRICT exercise_type FROM subject_types WHERE type_name='演習';

    INSERT INTO periods (period_no, start_time, end_time)
    VALUES (1, '09:15', '10:45'), (2, '11:00', '12:30'), (3, '13:30', '15:00'), (4, '15:15', '16:45')
    ON CONFLICT (period_no) DO UPDATE
    SET start_time = excluded.start_time, end_time = excluded.end_time;

    FOR plan IN
        WITH planned AS (
            SELECT s.code, s.title, p.period_no,
                (demo_today + p.start_time) AT TIME ZONE 'Asia/Tokyo' AS starts_at,
                (demo_today + p.end_time) AT TIME ZONE 'Asia/Tokyo' AS ends_at,
                (demo_today + COALESCE(s.example_base_at, p.start_time)) AT TIME ZONE 'Asia/Tokyo' AS base_at
            FROM (VALUES
                ('DEMO-WEB', '卒業研究', 1, time '09:30'),
                ('DEMO-DB', 'SpringBoot（基礎）', 2, NULL),
                ('DEMO-NET', '実践システム開発演習', 3, NULL)
            ) AS s(code, title, period_no, example_base_at)
            JOIN periods p ON p.period_no = s.period_no
        )
        , timed AS (
            SELECT code, title, period_no,
                CASE WHEN live_demo AND code='DEMO-DB' THEN date_trunc('second', CURRENT_TIMESTAMP) ELSE starts_at END AS starts_at,
                CASE WHEN live_demo AND code='DEMO-DB' THEN LEAST(CURRENT_TIMESTAMP + interval '90 minutes',
                    (demo_today + 1)::timestamp AT TIME ZONE 'Asia/Tokyo') ELSE ends_at END AS ends_at,
                CASE WHEN live_demo AND code='DEMO-DB' THEN date_trunc('second', CURRENT_TIMESTAMP) ELSE base_at END AS base_at
            FROM planned
        )
        SELECT timed.*,
            CASE WHEN CURRENT_TIMESTAMP >= ends_at THEN 'CLOSED'
                 WHEN CURRENT_TIMESTAMP >= base_at THEN 'OPEN'
                 ELSE 'NOT_STARTED' END AS stage
        FROM timed
        ORDER BY period_no
    LOOP
        INSERT INTO subjects (subject_code, subject_name, subject_type_id, is_active)
        VALUES (plan.code, plan.title, CASE WHEN plan.code = 'DEMO-DB' THEN lecture_type ELSE exercise_type END, true) RETURNING subject_id INTO demo_subject;
        INSERT INTO courses (course_code, subject_id, term_id, class_id, teacher_id, planned_total_periods,
            required_numerator, required_denominator, late_conversion_count, early_conversion_count, is_active)
        VALUES (plan.code, demo_subject, demo_term, demo_class, demo_teacher, 15, 2, 3, 3, 3, true)
        RETURNING course_id INTO demo_course;
        INSERT INTO course_students (course_id, student_id, valid_from, assignment_source)
        SELECT demo_course, student_id, demo_today - 100, 'CLASS'
        FROM class_memberships WHERE class_id = demo_class;
        -- 6回の確定履歴、当日の1回、今後の8回で計15時限。
        WITH candidates AS (
            SELECT demo_today + offset_days AS day, sign(offset_days)::int AS direction
            FROM generate_series(-100,100) offset_days
            WHERE offset_days <> 0 AND extract(isodow FROM demo_today + offset_days)=weekday
              AND demo_today + offset_days NOT BETWEEN winter_start AND winter_end
        ), ranked AS (
            SELECT day, direction * row_number() OVER (PARTITION BY direction ORDER BY abs(day-demo_today)) AS n
            FROM candidates
        ), dates AS (
            SELECT n,day,(day+p.start_time) AT TIME ZONE 'Asia/Tokyo' AS start_at,
                (day+p.end_time) AT TIME ZONE 'Asia/Tokyo' AS end_at
            FROM ranked JOIN periods p ON p.period_no=plan.period_no WHERE n BETWEEN -6 AND 8
        ), history AS (
            INSERT INTO lessons (course_id, teacher_id, classroom_id, seat_layout_version, period_no, lesson_date, starts_at, ends_at,
                delivery_mode, execution_status, is_makeup, attendance_state, late_after_at,
                attendance_base_at, early_leave_before_at, attendance_rule_note, attendance_rule_set_by_user_id,
                attendance_rule_set_at, finalized_at, finalized_by_user_id)
            SELECT demo_course, demo_teacher, demo_room, demo_layout, plan.period_no, day, start_at, end_at,
                'NORMAL', CASE WHEN n<0 THEN 'HELD' ELSE 'PLANNED' END, false,
                CASE WHEN n<0 THEN 'FINALIZED' ELSE 'NOT_STARTED' END, start_at + interval '5 minutes',
                CASE WHEN n<0 THEN start_at END, CASE WHEN n<0 THEN start_at + interval '30 minutes' END,
                CASE WHEN n<0 THEN '発表用の確定履歴' END, CASE WHEN n<0 THEN demo_teacher_user END,
                CASE WHEN n<0 THEN start_at END, CASE WHEN n<0 THEN end_at END,
                CASE WHEN n<0 THEN demo_teacher_user END
            FROM dates RETURNING lesson_id, lesson_date, starts_at, ends_at
        )
        INSERT INTO attendances (lesson_id, student_id, status_code, is_late, is_early_leave,
            registered_at, registration_method, updated_at)
        SELECT h.lesson_id, m.student_id, CASE WHEN d.n=-3 THEN 'ABSENT' ELSE 'PRESENT' END,
            d.n=-2, false, CASE WHEN d.n<>-3 THEN h.starts_at +
                CASE WHEN d.n=-2 THEN interval '7 minutes' ELSE interval '1 minute' END END,
            CASE WHEN d.n<>-3 THEN 'MANUAL' END, h.ends_at
        FROM history h JOIN dates d ON d.day=h.lesson_date
        CROSS JOIN class_memberships m WHERE m.class_id=demo_class AND d.n<0;

        INSERT INTO lessons (course_id, teacher_id, classroom_id, seat_layout_version, period_no, lesson_date, starts_at, ends_at,
            delivery_mode, execution_status, is_makeup, attendance_state, late_after_at, attendance_base_at,
            early_leave_before_at, attendance_rule_note, attendance_rule_set_by_user_id, attendance_rule_set_at)
        VALUES (demo_course, demo_teacher, demo_room, demo_layout, plan.period_no, (plan.starts_at AT TIME ZONE 'Asia/Tokyo')::date,
            plan.starts_at, plan.ends_at, 'NORMAL', CASE WHEN plan.stage = 'NOT_STARTED' THEN 'PLANNED' ELSE 'HELD' END,
            false, plan.stage, CASE WHEN plan.stage = 'NOT_STARTED' THEN plan.starts_at ELSE plan.base_at + interval '5 minutes' END,
            CASE WHEN plan.stage <> 'NOT_STARTED' THEN plan.base_at END,
            CASE WHEN plan.stage <> 'NOT_STARTED' THEN plan.base_at + interval '30 minutes' END,
            CASE WHEN plan.stage <> 'NOT_STARTED' THEN '授業開始時に出席の判定時刻を確認' END,
            CASE WHEN plan.stage <> 'NOT_STARTED' THEN demo_teacher_user END,
            CASE WHEN plan.stage <> 'NOT_STARTED' THEN plan.base_at END)
        RETURNING lesson_id INTO demo_lesson;

        IF plan.code = 'DEMO-WEB' AND plan.stage = 'CLOSED' THEN
            INSERT INTO attendance_sessions (lesson_id, token_hash, issued_by_user_id, opened_at, expires_at, closed_at)
            VALUES (demo_lesson, repeat('d', 64), demo_teacher_user, plan.base_at,
                plan.base_at + interval '20 minutes', plan.base_at + interval '20 minutes')
            RETURNING session_id INTO closed_qr;

            INSERT INTO attendances (lesson_id, student_id, status_code, is_late, is_early_leave, registered_at,
                registration_method, qr_session_id, updated_at)
            SELECT demo_lesson, student_id,
                CASE WHEN attendance_no IN (4, 12, 18, 23) THEN 'PENDING'
                     WHEN attendance_no = 11 THEN 'APPROVED_ABSENCE' ELSE 'PRESENT' END,
                attendance_no IN (3, 9, 27), false,
                CASE WHEN attendance_no NOT IN (4, 11, 12, 18, 23) THEN plan.base_at +
                    CASE WHEN attendance_no IN (3, 9, 27) THEN interval '8 minutes' ELSE interval '2 minutes' END END,
                CASE WHEN attendance_no NOT IN (4, 11, 12, 18, 23) THEN 'QR' END,
                CASE WHEN attendance_no NOT IN (4, 11, 12, 18, 23) THEN closed_qr END, now()
            FROM class_memberships WHERE class_id = demo_class;

            INSERT INTO attendance_verification_logs (attendance_id, lesson_id, student_id, qr_session_id, attempted_at,
                browser_hash, result_code, check_state, checked_at)
            SELECT a.attendance_id, a.lesson_id, a.student_id, a.qr_session_id, a.registered_at,
                repeat('a', 64), 'REGISTERED', 'REVIEW_REQUIRED', a.registered_at + interval '3 seconds'
            FROM attendances a JOIN class_memberships m ON m.student_id = a.student_id AND m.class_id = demo_class
            WHERE a.lesson_id = demo_lesson AND m.attendance_no IN (7, 17);
        ELSIF plan.stage IN ('OPEN', 'CLOSED') THEN
            INSERT INTO attendances (lesson_id, student_id, status_code, is_late, is_early_leave, registered_at, registration_method, updated_at)
            SELECT demo_lesson, student_id, CASE WHEN attendance_no BETWEEN 2 AND 19 THEN 'PRESENT' ELSE 'PENDING' END,
                false, false, CASE WHEN attendance_no BETWEEN 2 AND 19 THEN plan.base_at END,
                CASE WHEN attendance_no BETWEEN 2 AND 19 THEN 'MANUAL' END, now()
            FROM class_memberships WHERE class_id = demo_class;
        END IF;
    END LOOP;
  FOR item IN SELECT * FROM (VALUES ('DEMO-SPRING-APP','SpringBoot（応用）',1),('DEMO-PRESENT-SKILLS','プレゼンテーション技法',2)) x(code,title,p) LOOP
    INSERT INTO subjects(subject_code,subject_name,subject_type_id,is_active)
      SELECT item.code,item.title,subject_type_id,true FROM subject_types WHERE type_name='講義' RETURNING subject_id INTO STRICT demo_subject;
    INSERT INTO courses(course_code,subject_id,term_id,class_id,teacher_id,planned_total_periods,required_numerator,required_denominator,late_conversion_count,early_conversion_count,is_active)
      VALUES(item.code,demo_subject,demo_term,demo_class,demo_teacher,15,2,3,3,3,true) RETURNING course_id INTO demo_course;
    INSERT INTO course_students(course_id,student_id,valid_from,assignment_source)
      SELECT demo_course,m.student_id,m.valid_from,'CLASS' FROM class_memberships m JOIN students USING(student_id) JOIN users USING(user_id)
      WHERE m.class_id=demo_class AND m.valid_until IS NULL;
    FOR meeting IN
      WITH candidates AS (
        SELECT demo_today + i AS dt, sign(i) AS direction
        FROM generate_series(-100,100) i
        WHERE i<>0 AND extract(isodow FROM demo_today+i) = (weekday % 5) + 1
          AND demo_today+i NOT BETWEEN winter_start AND winter_end
      ), ranked AS (
        SELECT dt, direction * row_number() OVER (PARTITION BY direction ORDER BY abs(dt-demo_today)) AS position
        FROM candidates
      )
      SELECT dt, dt+p.start_time AS start_time, dt+p.end_time AS end_time, row_number() OVER (ORDER BY dt) AS n
      FROM ranked JOIN periods p ON p.period_no=item.p WHERE position BETWEEN -8 AND 7 LOOP
      INSERT INTO lessons(course_id,teacher_id,classroom_id,seat_layout_version,period_no,lesson_date,starts_at,ends_at,delivery_mode,
          execution_status,attendance_state,is_makeup,late_after_at,attendance_base_at,finalized_at,finalized_by_user_id,plan_treatment)
      VALUES(demo_course,demo_teacher,demo_room,demo_layout,item.p,meeting.dt,meeting.start_time,meeting.end_time,'NORMAL',
        CASE WHEN meeting.n<=8 THEN 'HELD' ELSE 'PLANNED' END,CASE WHEN meeting.n<=8 THEN 'FINALIZED' ELSE 'NOT_STARTED' END,false,
        meeting.start_time,CASE WHEN meeting.n<=8 THEN meeting.start_time END,CASE WHEN meeting.n<=8 THEN meeting.end_time END,
        CASE WHEN meeting.n<=8 THEN demo_teacher_user END,'COUNT') RETURNING lesson_id INTO demo_lesson;
      IF meeting.n<=8 THEN
        WITH outcomes AS (SELECT cs.student_id, CASE
          WHEN login_id='presentation-01' AND item.p=1 THEN 'PRESENT'
          WHEN login_id='presentation-01' AND item.p=2 AND meeting.n IN (1,2) THEN 'ABSENT'
          WHEN login_id='presentation-01' AND item.p=2 AND meeting.n IN (3,4) THEN 'LATE'
          WHEN login_id='presentation-01' AND item.p=2 AND meeting.n=5 THEN 'EARLY'
          WHEN login_id='presentation-01' THEN 'PRESENT'
          WHEN (right(login_id,2)::integer+meeting.n+item.p)%17=0 THEN 'APPROVED_ABSENCE'
          WHEN (right(login_id,2)::integer*item.p+meeting.n)%11=0 THEN 'ABSENT'
          WHEN (right(login_id,2)::integer+meeting.n)%7=0 THEN 'LATE' ELSE 'PRESENT' END AS result
          FROM course_students cs JOIN students USING(student_id) JOIN users USING(user_id) WHERE cs.course_id=demo_course)
        INSERT INTO attendances(lesson_id,student_id,status_code,is_late,is_early_leave,registered_at,left_at,registration_method,updated_at)
          SELECT demo_lesson,student_id,CASE WHEN result IN ('LATE','EARLY') THEN 'PRESENT' ELSE result END,result='LATE',result='EARLY',
            CASE WHEN result='LATE' THEN meeting.start_time+interval '10 minutes' WHEN result IN ('PRESENT','EARLY') THEN meeting.start_time END,
            CASE WHEN result='EARLY' THEN meeting.end_time-interval '15 minutes' END,'MANUAL',meeting.end_time FROM outcomes;
      END IF;
    END LOOP;
  END LOOP;
    WITH numbered AS (
        SELECT seat_id,row_number() OVER(ORDER BY row_position,column_position,seat_id) AS n
        FROM seats WHERE classroom_id=demo_room AND layout_version=demo_layout AND is_active
    )
    INSERT INTO seat_assignments(lesson_id,student_id,seat_id)
    SELECT l.lesson_id,m.student_id,s.seat_id FROM lessons l JOIN courses c USING(course_id)
    JOIN class_memberships m ON m.class_id=c.class_id JOIN numbered s ON s.n=m.attendance_no
    WHERE c.class_id=demo_class AND l.classroom_id=demo_room AND l.seat_layout_version=demo_layout;
END
$$;
\ir presentation-samples.sql
COMMIT;
