package com.attenda.backend.attendance;

import com.attenda.backend.auth.CurrentUser;
import com.attenda.backend.common.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class SeatService {
    private final JdbcTemplate jdbc;private final AttendanceRepository repo;
    public SeatService(JdbcTemplate jdbc,AttendanceRepository repo){this.jdbc=jdbc;this.repo=repo;}
    @Transactional(readOnly=true)
    public Object options(CurrentUser user, java.time.LocalDate day) {
        if (!user.admin()) throw ApiException.forbidden();
        var result=Rows.one(jdbc,"""
            SELECT (SELECT max(lesson_date) FROM lessons WHERE lesson_date<? AND execution_status<>'CANCELLED') AS previous,
                   (SELECT min(lesson_date) FROM lessons WHERE lesson_date>? AND execution_status<>'CANCELLED') AS following
            """,day,day);
        result.put("items",Rows.query(jdbc,"""
            SELECT l.lesson_id, l.period_no, s.subject_name, c.course_code, cl.class_name, u.display_name AS teacher,
                   r.classroom_name, l.attendance_state, l.delivery_mode,
                   to_char(l.starts_at AT TIME ZONE 'Asia/Tokyo','HH24:MI') AS start
              FROM lessons l JOIN courses c USING(course_id) JOIN subjects s USING(subject_id)
              JOIN classes cl ON cl.class_id=c.class_id JOIN teachers t ON t.teacher_id=l.teacher_id
              JOIN users u ON u.user_id=t.user_id LEFT JOIN classrooms r ON r.classroom_id=l.classroom_id
             WHERE l.lesson_date=? AND l.execution_status<>'CANCELLED'
             ORDER BY l.starts_at,cl.class_name,s.subject_name,l.lesson_id
            """,day));
        return result;
    }

    private Map<String,Object> lesson(CurrentUser u,long id,boolean lock){
        if(!u.admin()&&(!"TEACHER".equals(u.role())||u.teacherId()==null))throw ApiException.forbidden();
        Map<String,Object> l=Rows.one(jdbc,"SELECT * FROM lessons WHERE lesson_id=?"+(lock?" FOR UPDATE":""),id);
        if(!u.admin()&&!Objects.equals(l.get("teacherId"),u.teacherId()))throw ApiException.forbidden();return l;
    }
    @Transactional(readOnly=true)
    public Map<String,Object> view(CurrentUser u,long id){Map<String,Object> l=lesson(u,id,false);List<Map<String,Object>> seats=List.of();Set<String> assigned=new HashSet<>();
        if(l.get("classroomId")!=null){seats=Rows.query(jdbc,"""
            SELECT s.seat_id,s.seat_code,s.row_position,s.column_position,s.is_active AND x.seat_id IS NULL AS is_active,
                   x.seat_id IS NOT NULL AS excluded,sa.student_id
            FROM seats s LEFT JOIN seat_assignments sa ON sa.seat_id=s.seat_id AND sa.lesson_id=?
            LEFT JOIN lesson_seat_exclusions x ON x.seat_id=s.seat_id AND x.lesson_id=?
            WHERE s.classroom_id=? AND s.layout_version=? ORDER BY s.row_position,s.column_position
            """,id,id,Long.parseLong(l.get("classroomId").toString()),l.get("seatLayoutVersion"));}
        List<AttendanceDtos.Student> roster=repo.roster(id);
        for(Map<String,Object> s:seats){String student=(String)s.get("studentId");if(student!=null){assigned.add(student);roster.stream().filter(r->r.studentId().equals(student)).findFirst().ifPresent(r->s.put("student",r));}}
        Map<String,Object> out=new LinkedHashMap<>();
        out.put("revision", AttendanceService.hash(id+":"+l.get("classroomId")+":"+l.get("seatLayoutVersion")+":"+seats+":"+roster));
        out.put("lesson",repo.detail(id));out.put("classroomName",l.get("classroomId")==null?null:jdbc.queryForObject("SELECT classroom_name FROM classrooms WHERE classroom_id=?",String.class,Long.parseLong(l.get("classroomId").toString())));out.put("seats",seats);out.put("unassigned",roster.stream().filter(r->!assigned.contains(r.studentId())).toList());return out;
    }
    @Transactional(readOnly = true)
    public Object layouts(CurrentUser user, long classroomId) {
        if (!user.admin()) throw ApiException.forbidden();
        return Map.of("items", Rows.query(jdbc, """
            SELECT layout_version, max(row_position) row_count,
                   max(column_position) column_count, count(*) seat_count
            FROM seats
            WHERE classroom_id = ?
            GROUP BY layout_version
            ORDER BY layout_version DESC
            """, classroomId));
    }
    public Object createLayout(CurrentUser u,long classroom,Map<String,Object> body){
        if(!u.admin())throw ApiException.forbidden();Input.fields(body,"rows","columns");int rows=Input.integer(body,"rows",true),columns=Input.integer(body,"columns",true);
        if(rows<1||rows>30||columns<1||columns>30||rows*columns>500)throw ApiException.bad("行・列は1〜30、座席数は500以内です。");
        Rows.one(jdbc,"SELECT classroom_id FROM classrooms WHERE classroom_id=? FOR UPDATE",classroom);int version=jdbc.queryForObject("SELECT COALESCE(max(layout_version),0)+1 FROM seats WHERE classroom_id=?",Integer.class,classroom);
        for(int r=1;r<=rows;r++)for(int c=1;c<=columns;c++)jdbc.update("INSERT INTO seats(classroom_id,layout_version,seat_code,row_position,column_position,is_active) VALUES (?,?,?,?,?,true)",classroom,version,"R"+r+"-C"+c,r,c);
        jdbc.update("UPDATE classrooms SET current_layout_version=? WHERE classroom_id=?",version,classroom);return Map.of("classroomId",Long.toString(classroom),"layoutVersion",version,"seatCount",rows*columns);
    }
    public Object assign(CurrentUser u,long id,Map<String,Object> body){
        if(!u.admin())throw ApiException.forbidden();Map<String,Object> l=lesson(u,id,true);if(!"NOT_STARTED".equals(l.get("attendanceState")))throw ApiException.conflict("SEATS_LOCKED","座席割当は授業の開始前に行ってください。");
        Input.fields(body,"items","revision","excludedSeatIds");
        if ("CANCELLED".equals(l.get("executionStatus"))) throw ApiException.bad("休講の座席は変更できません。");
        if (!view(u,id).get("revision").equals(body.get("revision")))
            throw ApiException.conflict("STALE_SEATS","座席または名簿が更新されました。再読み込みしてから割り当ててください。");
        if(!(body.get("items") instanceof List<?> items)||items.size()>500)throw ApiException.bad("座席割当の件数を確認してください。");
        Set<Long> excluded=new HashSet<>();
        if (body.containsKey("excludedSeatIds")) {
            if (!(body.get("excludedSeatIds") instanceof List<?> ids) || ids.size()>500)
                throw ApiException.bad("使用しない席を確認してください。");
            for(Object value:ids) excluded.add(Input.id(value));
            var available=jdbc.queryForList("""
                SELECT s.seat_id FROM seats s JOIN lessons l ON l.classroom_id=s.classroom_id
                AND l.seat_layout_version=s.layout_version WHERE l.lesson_id=? AND s.is_active
                """,Long.class,id);
            if(!available.containsAll(excluded)) throw ApiException.bad("別の配置の座席は指定できません。");
        } else {
            excluded.addAll(jdbc.queryForList("SELECT seat_id FROM lesson_seat_exclusions WHERE lesson_id=?",Long.class,id));
        }
        Set<Long> students=new HashSet<>(),seats=new HashSet<>();List<long[]> assignments=new ArrayList<>();
        for(Object item:items){if(!(item instanceof Map<?,?> m)||!m.keySet().equals(Set.of("studentId","seatId")))throw ApiException.bad("割当の項目を確認してください。");long student=Input.id(m.get("studentId")),seat=Input.id(m.get("seatId"));
            if(excluded.contains(seat)) throw ApiException.bad("使用しない席には割り当てられません。");
            if(!students.add(student)||!seats.add(seat))throw ApiException.conflict("SEAT_DUPLICATE","一人一席・一席一人で指定してください。");
            if(!Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM course_students WHERE course_id=? AND student_id=? AND valid_from<=?::date AND (valid_until IS NULL OR ?::date<valid_until))",Boolean.class,Long.parseLong(l.get("courseId").toString()),student,l.get("lessonDate"),l.get("lessonDate"))))throw ApiException.bad("対象外の学生です。");
            if(l.get("classroomId")==null||!Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM seats WHERE seat_id=? AND classroom_id=? AND layout_version=? AND is_active=true)",Boolean.class,seat,Long.parseLong(l.get("classroomId").toString()),l.get("seatLayoutVersion"))))throw ApiException.bad("当日の教室・配置版の有効な座席を選んでください。");
            assignments.add(new long[]{student,seat});}
        jdbc.update("DELETE FROM lesson_seat_exclusions WHERE lesson_id=?",id);
        for(long seat:excluded) jdbc.update("INSERT INTO lesson_seat_exclusions(lesson_id,seat_id) VALUES (?,?)",id,seat);
        jdbc.update("DELETE FROM seat_assignments WHERE lesson_id=?",id);for(long[] a:assignments)jdbc.update("INSERT INTO seat_assignments(lesson_id,student_id,seat_id) VALUES (?,?,?)",id,a[0],a[1]);return view(u,id);
    }
}
