package com.attenda.backend.attendance;

import com.attenda.backend.auth.CurrentUser;
import com.attenda.backend.common.ApiException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import static com.attenda.backend.attendance.AttendanceDtos.*;

@Repository
public class AttendanceRepository {
    private final JdbcTemplate jdbc;
    public AttendanceRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    private static final String SELECT = """
        SELECT l.*, c.class_id, s.subject_name, cl.class_name,
            CASE WHEN l.delivery_mode='ONLINE' THEN 'Web授業' ELSE room.classroom_name END AS classroom_name,
            rule_user.display_name rule_set_by_name, a.status_code, a.left_at, a.registered_at IS NOT NULL AND a.status_code='PENDING' AS awaiting_teacher,
            COALESCE(a.is_late,false) is_late, COALESCE(a.is_early_leave,false) is_early_leave
        FROM lessons l JOIN courses c ON c.course_id=l.course_id
        JOIN subjects s ON s.subject_id=c.subject_id JOIN classes cl ON cl.class_id=c.class_id
        LEFT JOIN users rule_user ON rule_user.user_id=l.attendance_rule_set_by_user_id
        LEFT JOIN classrooms room ON room.classroom_id=l.classroom_id
        """;
    static OffsetDateTime date(ResultSet rs, String key) throws SQLException { return rs.getObject(key, OffsetDateTime.class); }
    private static OffsetDateTime departureBoundary(ResultSet rs) throws SQLException {
        OffsetDateTime base = date(rs,"attendance_base_at");
        return EarlyDeparture.boundary(base == null ? date(rs,"starts_at") : base, date(rs,"ends_at"));
    }
    private static String status(ResultSet rs) throws SQLException {
        return EarlyDeparture.status(rs.getString("status_code"), rs.getBoolean("is_early_leave"),
            date(rs,"left_at"), departureBoundary(rs));
    }
    private Lesson lesson(ResultSet rs, int n) throws SQLException {
        return new Lesson(rs.getString("lesson_id"),rs.getString("course_id"),rs.getString("subject_name"),rs.getString("class_name"),
            rs.getString("classroom_name"),rs.getObject("lesson_date",LocalDate.class),rs.getObject("period_no",Integer.class),date(rs,"starts_at"),date(rs,"ends_at"),
            rs.getString("attendance_state"),rs.getString("execution_status"),status(rs),rs.getBoolean("is_late"),rs.getBoolean("is_early_leave"), date(rs,"attendance_base_at"),date(rs,"late_after_at"),date(rs,"absent_after_at"),"NOT_STARTED".equals(rs.getString("attendance_state")) ? null : departureBoundary(rs),rs.getString("attendance_rule_note"),rs.getString("rule_set_by_name"),date(rs,"attendance_rule_set_at"),rs.getString("classroom_id"),rs.getObject("seat_layout_version",Integer.class),rs.getBoolean("awaiting_teacher"),rs.getBoolean("is_makeup"));
    }
    List<Lesson> studentLessons(CurrentUser user, LocalDate day) {
        return jdbc.query(SELECT+"""
            JOIN course_students cs ON cs.course_id=l.course_id AND cs.student_id=?
              AND cs.valid_from<=l.lesson_date AND (cs.valid_until IS NULL OR l.lesson_date<cs.valid_until)
            LEFT JOIN attendances a ON a.lesson_id=l.lesson_id AND a.student_id=cs.student_id
            WHERE l.lesson_date=? AND c.is_active=true ORDER BY l.starts_at,l.lesson_id
            """,this::lesson,user.student(),day);
    }
    List<Lesson> unfinished(CurrentUser user, OffsetDateTime now) {
        String sql = SELECT + """
            LEFT JOIN attendances a ON false
            WHERE c.is_active AND l.execution_status <> 'CANCELLED' AND l.attendance_state <> 'FINALIZED'
              AND (l.attendance_state='CLOSED' OR l.ends_at<=?)
            """ + (user.admin() ? "" : " AND l.teacher_id=?") + " ORDER BY l.ends_at DESC,l.lesson_id";
        return jdbc.query(sql,this::lesson,user.admin() ? new Object[]{now} : new Object[]{now, Long.valueOf(user.teacherId())});
    }

    List<Lesson> teacherLessons(CurrentUser user, LocalDate day) {
        return jdbc.query(SELECT+" LEFT JOIN attendances a ON false WHERE l.lesson_date=? AND c.is_active=true"
            +(user.admin()?"":" AND l.teacher_id=?")+" ORDER BY l.starts_at,l.lesson_id",this::lesson,
            user.admin()?new Object[]{day}:new Object[]{day,Long.valueOf(user.teacherId())});
    }
    Map<String,Object> raw(long id, boolean lock) {
        return jdbc.queryForList("SELECT * FROM lessons WHERE lesson_id=?"+(lock?" FOR UPDATE":""),id)
            .stream().findFirst().orElseThrow(ApiException::missing);
    }
    Lesson detail(long id) {
        return jdbc.query(SELECT+" LEFT JOIN attendances a ON false WHERE l.lesson_id=?",this::lesson,id).stream().findFirst().orElseThrow(ApiException::missing);
    }
    boolean eligible(long course, long student, LocalDate day) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM course_students cs JOIN courses c ON c.course_id=cs.course_id
              WHERE cs.course_id=? AND cs.student_id=? AND c.is_active=true
              AND cs.valid_from<=? AND (cs.valid_until IS NULL OR ?<cs.valid_until))
            """,Boolean.class,course,student,day,day));
    }
    List<Student> roster(long id) {
        return jdbc.query("""
            SELECT s.student_id,s.student_no,u.display_name,a.attendance_id,a.status_code,
              COALESCE(a.is_late,false) is_late,COALESCE(a.is_early_leave,false) is_early_leave,
              a.registered_at,a.left_at,a.remarks,a.registration_method,cm.attendance_no,COALESCE(a.version,0) version,
              l.attendance_base_at,l.starts_at,l.ends_at,
              v.check_state,v.reviewed_at,reviewer.display_name reviewer_name,v.review_reason
            FROM lessons l JOIN course_students cs ON cs.course_id=l.course_id
              AND cs.valid_from<=l.lesson_date AND (cs.valid_until IS NULL OR l.lesson_date<cs.valid_until)
            JOIN students s ON s.student_id=cs.student_id JOIN users u ON u.user_id=s.user_id
            JOIN courses c ON c.course_id=l.course_id
            LEFT JOIN LATERAL (SELECT m.attendance_no FROM class_memberships m WHERE m.student_id=s.student_id AND m.class_id=c.class_id
              AND m.valid_from<=l.lesson_date AND (m.valid_until IS NULL OR l.lesson_date<m.valid_until) ORDER BY m.valid_from DESC LIMIT 1) cm ON true
            LEFT JOIN attendances a ON a.lesson_id=l.lesson_id AND a.student_id=s.student_id
            LEFT JOIN attendance_verification_logs v ON v.attendance_id=a.attendance_id
            LEFT JOIN users reviewer ON reviewer.user_id=v.reviewed_by_user_id
            WHERE l.lesson_id=? ORDER BY cm.attendance_no NULLS LAST,s.student_no
            """,(rs,n)-> new Student(rs.getString("student_id"),rs.getString("student_no"),rs.getString("display_name"),
              rs.getString("attendance_id"),status(rs),rs.getBoolean("is_late"),rs.getBoolean("is_early_leave"),
              date(rs,"registered_at"),date(rs,"left_at"),rs.getInt("version"),rs.getString("remarks"),rs.getString("registration_method"),rs.getObject("attendance_no",Integer.class),
              rs.getString("check_state") == null ? null : new Verification(rs.getString("check_state"),
                  date(rs,"reviewed_at"),rs.getString("reviewer_name"),rs.getString("review_reason"))),id);
    }
    String snapshot(long id) { return jdbc.queryForObject("SELECT to_jsonb(a)::text FROM attendances a WHERE attendance_id=?",String.class,id); }
    void history(long id, String before, String reason, long user, OffsetDateTime now) {
        jdbc.update("""
            INSERT INTO attendance_histories(attendance_id,before_values,after_values,reason,changed_by_user_id,changed_at)
            VALUES (?,?::jsonb,?::jsonb,?,?,?)
            """,id,before,snapshot(id),reason,user,now);
    }
}
