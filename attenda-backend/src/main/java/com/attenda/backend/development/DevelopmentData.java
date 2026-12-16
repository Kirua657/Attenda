package com.attenda.backend.development;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.LocalTime;
import java.nio.charset.StandardCharsets;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** devプロファイル限定。架空データだけを追加し、既存の出席・パスワードを上書きしない。 */
@Component
@Profile("dev")
public class DevelopmentData implements ApplicationRunner {
    private final JdbcTemplate jdbc;
    private final PasswordEncoder encoder;
    private final Environment env;
    private final Clock clock;
    public DevelopmentData(JdbcTemplate jdbc,PasswordEncoder encoder,Environment env,Clock clock) { this.jdbc=jdbc;this.encoder=encoder;this.env=env;this.clock=clock; }
    private long id(String sql,Object... args) { return jdbc.queryForObject(sql,Long.class,args); }
    private long account(String login,String name,String role,String password) {
        return id("""
            INSERT INTO users(login_id,password_hash,display_name,role,is_active,created_at,updated_at)
            VALUES (?,?,?,?,true,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)
            ON CONFLICT(login_id) DO UPDATE SET login_id=excluded.login_id RETURNING user_id
            """,login,encoder.encode(password),name,role);
    }
    @Override @Transactional public void run(ApplicationArguments args) {
        String pass=env.getProperty("ATTENDA_DEV_PASSWORD");
        if(pass==null || pass.length()<12 || pass.getBytes(StandardCharsets.UTF_8).length>72)
            throw new IllegalStateException("dev起動には12文字以上かつUTF-8で72バイト以内のATTENDA_DEV_PASSWORDを設定してください。");
        LocalDate today=LocalDate.now(clock.withZone(ZoneId.of("Asia/Tokyo")));
        long teacherUser=account("teacher-demo","検証用 教員A","TEACHER",pass);
        long otherUser=account("teacher-other","検証用 教員B","TEACHER",pass);
        account("admin-demo","検証用 管理者","ADMIN",pass);
        long teacher=id("INSERT INTO teachers(user_id,teacher_code,is_active) VALUES (?,'DEV-T1',true) ON CONFLICT(user_id) DO UPDATE SET user_id=excluded.user_id RETURNING teacher_id",teacherUser);
        long other=id("INSERT INTO teachers(user_id,teacher_code,is_active) VALUES (?,'DEV-T2',true) ON CONFLICT(user_id) DO UPDATE SET user_id=excluded.user_id RETURNING teacher_id",otherUser);
        long clazz=id("INSERT INTO classes(academic_year,class_name,grade,is_active) VALUES (?,'検証クラスA',1,true) ON CONFLICT(academic_year,class_name) DO UPDATE SET class_name=excluded.class_name RETURNING class_id",today.getYear());
        // 検証用 教員A を検証クラスAの担任にする（管理者が別の担任にした場合は上書きしない）
        jdbc.update("UPDATE classes SET homeroom_teacher_id=? WHERE class_id=? AND homeroom_teacher_id IS NULL",teacher,clazz);
        long term=id("INSERT INTO academic_terms(academic_year,term_name,starts_on,ends_on) VALUES (?,'検証用',?,?) ON CONFLICT(academic_year,term_name) DO UPDATE SET term_name=excluded.term_name RETURNING term_id",today.getYear(),today.withDayOfYear(1),today.withMonth(12).withDayOfMonth(31));
        long type=id("INSERT INTO subject_types(type_name,required_numerator,required_denominator) VALUES ('講義',2,3) ON CONFLICT(type_name) DO UPDATE SET type_name=excluded.type_name RETURNING subject_type_id");
        long subject=id("INSERT INTO subjects(subject_code,subject_name,subject_type_id,is_active) VALUES ('DEV-S1','検証用 出席受付の練習',?,true) ON CONFLICT(subject_code) DO UPDATE SET subject_code=excluded.subject_code RETURNING subject_id",type);
        jdbc.update("INSERT INTO periods(period_no,start_time,end_time) VALUES (1,?,?) ON CONFLICT(period_no) DO NOTHING",LocalTime.of(9,0),LocalTime.of(9,50));
        for(int i=1;i<=2;i++) {
            long course=id("""
                INSERT INTO courses(course_code,subject_id,term_id,class_id,teacher_id,planned_total_periods,required_numerator,required_denominator,late_conversion_count,early_conversion_count,is_active)
                VALUES (?,?,?,?,?,30,2,3,3,3,true) ON CONFLICT(course_code) DO UPDATE SET course_code=excluded.course_code RETURNING course_id
                ""","DEV-C"+i,subject,term,clazz,i==1?teacher:other);
            for(int n=1;n<=3;n++) {
                long user=account("student-"+(char)('a'+n-1),"検証用 学生"+(char)('A'+n-1),"STUDENT",pass);
                long student=id("INSERT INTO students(user_id,student_no,student_state) VALUES (?,?,'ENROLLED') ON CONFLICT(user_id) DO UPDATE SET user_id=excluded.user_id RETURNING student_id",user,"DEV-S"+n);
                jdbc.update("INSERT INTO class_memberships(student_id,class_id,attendance_no,valid_from) VALUES (?,?,?,?) ON CONFLICT(student_id,class_id,valid_from) DO NOTHING",student,clazz,n,today.withDayOfYear(1));
                if((i==1 && n<=2) || (i==2 && n==3)) jdbc.update("INSERT INTO course_students(course_id,student_id,valid_from,assignment_source) VALUES (?,?,?,'CLASS') ON CONFLICT(course_id,student_id) DO NOTHING",course,student,today.withDayOfYear(1));
            }
            OffsetDateTime now=OffsetDateTime.now(clock).withNano(0);
            Boolean hasLesson=jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM lessons WHERE course_id=? AND lesson_date=? AND ends_at>? AND attendance_state<>'FINALIZED')",Boolean.class,course,today,now);
            if(!Boolean.TRUE.equals(hasLesson)) jdbc.update("""
                INSERT INTO lessons(course_id,teacher_id,period_no,lesson_date,starts_at,ends_at,delivery_mode,execution_status,is_makeup,attendance_state,late_after_at,plan_treatment)
                VALUES (?,?,1,?,?,?,'NORMAL','PLANNED',false,'NOT_STARTED',?,'COUNT')
                """,course,i==1?teacher:other,today,now.minusMinutes(1),now.plusMinutes(50),now.plusMinutes(5));
        }
    }
}
