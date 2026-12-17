package com.attenda.backend.attendance;

import com.attenda.backend.auth.CurrentUser;
import com.attenda.backend.common.*;
import java.time.*;
import java.util.*;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 担任向けの閲覧専用の集計。担任は管理者がクラスに設定した教員（classes.homeroom_teacher_id）。
 * 担任は自分のクラスに所属する学生の、全科目の出席日数・科目ごとの集計・授業ごとの出欠を見られる（訂正はできない）。
 * 管理者はすべてのクラスを見られる。
 */
@Service
@Transactional(readOnly=true)
public class HomeroomService {
    private final JdbcTemplate jdbc;private final Clock clock;private final Environment env;
    public HomeroomService(JdbcTemplate jdbc,Clock clock,Environment env){this.jdbc=jdbc;this.clock=clock;this.env=env;}

    private void staff(CurrentUser u){if(!u.admin()&&(!"TEACHER".equals(u.role())||u.teacherId()==null))throw ApiException.forbidden();}
    private LocalDate today(){return LocalDate.now(clock.withZone(ZoneId.of("Asia/Tokyo")));}

    /** 担任のクラス（管理者は有効なクラスすべて）と、選べる学期。 */
    public Map<String,Object> overview(CurrentUser u){
        staff(u);
        List<Map<String,Object>> classes=u.admin()
            ? Rows.query(jdbc,"SELECT class_id,academic_year,class_name,grade,department_name,major_name FROM classes WHERE is_active ORDER BY academic_year DESC,class_name")
            : Rows.query(jdbc,"SELECT class_id,academic_year,class_name,grade,department_name,major_name FROM classes WHERE is_active AND homeroom_teacher_id=? ORDER BY academic_year DESC,class_name",Long.parseLong(u.teacherId()));
        List<Map<String,Object>> terms=Rows.query(jdbc,"SELECT term_id,academic_year,term_name,starts_on,ends_on FROM academic_terms ORDER BY starts_on DESC");
        Map<String,Object> out=new LinkedHashMap<>();
        out.put("classes",classes);out.put("terms",terms);out.put("defaultTermId",defaultTerm(terms));
        return out;
    }
    private String defaultTerm(List<Map<String,Object>> terms){
        LocalDate today=today();
        for(Map<String,Object> t:terms)if(!LocalDate.parse(t.get("startsOn").toString()).isAfter(today)&&!LocalDate.parse(t.get("endsOn").toString()).isBefore(today))return t.get("termId").toString();
        for(Map<String,Object> t:terms)if(!LocalDate.parse(t.get("startsOn").toString()).isAfter(today))return t.get("termId").toString();
        return terms.isEmpty()?null:terms.get(terms.size()-1).get("termId").toString();
    }
    private Map<String,Object> term(String termId){
        if(termId==null||termId.isBlank())throw ApiException.bad("学期を選んでください。");
        try{return Rows.one(jdbc,"SELECT term_id,academic_year,term_name,starts_on,ends_on FROM academic_terms WHERE term_id=?",Long.parseLong(termId));}
        catch(NumberFormatException e){throw ApiException.bad("学期を確認してください。");}
    }
    private Map<String,Object> homeroomClass(CurrentUser u,long classId){
        staff(u);
        Map<String,Object> c=Rows.one(jdbc,"SELECT class_id,academic_year,class_name,grade,department_name,major_name,homeroom_teacher_id FROM classes WHERE class_id=?",classId);
        if(!u.admin()&&!Objects.equals(String.valueOf(c.get("homeroomTeacherId")),u.teacherId()))throw ApiException.forbidden();
        c.remove("homeroomTeacherId");return c;
    }
    /** 学生がこの学期に担任のクラスに所属していたか（管理者は常に可）。 */
    private void canSee(CurrentUser u,long student,Map<String,Object> t){
        staff(u);if(u.admin())return;
        Boolean ok=jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM class_memberships m JOIN classes c ON c.class_id=m.class_id
              WHERE m.student_id=? AND c.homeroom_teacher_id=? AND m.valid_from<=? AND (m.valid_until IS NULL OR m.valid_until>?))
            """,Boolean.class,student,Long.parseLong(u.teacherId()),t.get("endsOn"),t.get("startsOn"));
        if(!Boolean.TRUE.equals(ok))throw ApiException.forbidden();
    }
    /** 学生の、学期内のすべての授業（どの科目・どのクラスの授業でも）と出欠。 */
    private List<Map<String,Object>> lessons(long student,Map<String,Object> t){
        List<Map<String,Object>> rows=Rows.query(jdbc,"""
            SELECT l.lesson_id,l.lesson_date,l.period_no,l.starts_at,l.ends_at,l.attendance_base_at,l.execution_status,l.attendance_state,
                   s.subject_name,c.course_code,a.status_code,a.is_late,a.is_early_leave,a.left_at
            FROM attendances a JOIN lessons l ON l.lesson_id=a.lesson_id JOIN courses c ON c.course_id=l.course_id
            JOIN subjects s ON s.subject_id=c.subject_id
            WHERE a.student_id=? AND l.lesson_date BETWEEN ? AND ?
            ORDER BY l.lesson_date,l.starts_at
            """,student,t.get("startsOn"),t.get("endsOn"));
        // 30分未満の早退は欠課として扱う（集計と同じ判定）。カレンダーはこの値で色分けする。
        for(Map<String,Object> r:rows)r.put("effectiveStatus",r.get("statusCode")==null?null:ReportingService.attendanceStatus(r));
        return rows;
    }

    /** クラスの学生ごとの出席日数（学期ごと）。 */
    public Map<String,Object> classSummary(CurrentUser u,long classId,String termId){
        Map<String,Object> c=homeroomClass(u,classId),t=term(termId);
        List<Map<String,Object>> students=Rows.query(jdbc,"""
            SELECT DISTINCT ON (m.student_id) m.student_id,m.attendance_no,s.student_no,u.display_name,s.student_state
            FROM class_memberships m JOIN students s ON s.student_id=m.student_id JOIN users u ON u.user_id=s.user_id
            WHERE m.class_id=? AND m.valid_from<=? AND (m.valid_until IS NULL OR m.valid_until>?)
            ORDER BY m.student_id,m.valid_from DESC
            """,classId,t.get("endsOn"),t.get("startsOn"));
        students.sort(Comparator.comparingInt((Map<String,Object> s)->((Number)s.get("attendanceNo")).intValue()).thenComparing(s->String.valueOf(s.get("studentNo"))));
        List<Map<String,Object>> items=new ArrayList<>();
        for(Map<String,Object> s:students){
            Map<String,Object> row=new LinkedHashMap<>(s);
            row.putAll(ReportingService.dayCount(lessons(Long.parseLong(s.get("studentId").toString()),t)));
            items.add(row);
        }
        Map<String,Object> out=new LinkedHashMap<>();
        out.put("class",c);out.put("term",t);out.put("items",items);
        return out;
    }

    /** 学生1人の詳細：出席日数、科目ごとの集計、カレンダー用の授業ごとの出欠。 */
    public Map<String,Object> student(CurrentUser u,long studentId,String termId){
        Map<String,Object> t=term(termId);canSee(u,studentId,t);
        Map<String,Object> info=Rows.one(jdbc,"SELECT s.student_id,s.student_no,u.display_name,s.student_state FROM students s JOIN users u ON u.user_id=s.user_id WHERE s.student_id=?",studentId);
        List<Map<String,Object>> all=lessons(studentId,t);
        boolean forecastEnabled=env.getProperty("ATTENDA_DEVELOPMENT_FORECAST",Boolean.class,true);OffsetDateTime now=OffsetDateTime.now(clock);
        List<Map<String,Object>> courses=new ArrayList<>();
        for(Map<String,Object> c:Rows.query(jdbc,"""
            SELECT c.*,s.subject_name,t.term_name,t.starts_on,t.ends_on,cl.class_name,tu.display_name AS teacher_name
            FROM courses c JOIN subjects s ON s.subject_id=c.subject_id JOIN academic_terms t ON t.term_id=c.term_id
            JOIN classes cl ON cl.class_id=c.class_id JOIN teachers te ON te.teacher_id=c.teacher_id JOIN users tu ON tu.user_id=te.user_id
            WHERE c.term_id=? AND EXISTS(SELECT 1 FROM course_students x WHERE x.course_id=c.course_id AND x.student_id=?)
            ORDER BY c.course_code
            """,Long.parseLong(t.get("termId").toString()),studentId)){
            long course=Long.parseLong(c.get("courseId").toString());
            Map<String,Object> target=Rows.one(jdbc,"SELECT * FROM course_students WHERE course_id=? AND student_id=? ORDER BY valid_from DESC LIMIT 1",course,studentId);
            List<Map<String,Object>> lessons=new ArrayList<>();
            for(Map<String,Object> l:Rows.query(jdbc,"""
                SELECT l.*,a.status_code,a.left_at,COALESCE(a.is_late,false) is_late,COALESCE(a.is_early_leave,false) is_early_leave
                FROM lessons l LEFT JOIN attendances a ON a.lesson_id=l.lesson_id AND a.student_id=?
                WHERE l.course_id=? ORDER BY l.starts_at
                """,studentId,course))lessons.add(l);
            Map<String,Object> r=ReportingService.calculate(c,target,lessons,now,forecastEnabled);
            Map<String,Object> item=new LinkedHashMap<>();
            item.put("courseId",Long.toString(course));item.put("courseCode",c.get("courseCode"));item.put("subjectName",c.get("subjectName"));
            item.put("className",c.get("className"));item.put("teacherName",c.get("teacherName"));
            for(String k:List.of("finalizedPeriods","presentCount","rawAbsentCount","lateCount","earlyLeaveCount","approvedAbsenceCount","convertedAbsentCount",
                "absenceLimit","currentRate","belowRequiredRate","plannedTotalPeriods","calculationState"))item.put(k,r.get(k));
            Object limit=r.get("absenceLimit");
            item.put("remainingAbsences",limit==null?null:((Number)limit).intValue()-((Number)r.get("convertedAbsentCount")).intValue());
            courses.add(item);
        }
        Map<String,Object> out=new LinkedHashMap<>();
        out.put("student",info);out.put("term",t);out.put("days",ReportingService.dayCount(all));
        out.put("courses",courses);out.put("lessons",all);
        return out;
    }
}
