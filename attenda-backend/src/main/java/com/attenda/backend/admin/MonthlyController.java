package com.attenda.backend.admin;

import com.attenda.backend.notice.SchoolNotices;
import com.attenda.backend.auth.AuthService;
import com.attenda.backend.auth.CurrentUser;
import com.attenda.backend.common.ApiException;
import com.attenda.backend.common.Input;
import com.attenda.backend.common.Rows;
import java.io.IOException;
import java.time.*;
import java.util.*;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.json.JsonMapper;

@RestController
public class MonthlyController {
    private final SchoolNotices notices;
    record Slot(LocalDate date, int period, String courseId, String teacherId, String roomId, boolean online) {}
    record Draft(int revision, List<Slot> slots) {}
    record Period(int number, LocalTime start, LocalTime end) {}
    private final JdbcTemplate db;
    private final AuthService auth;
    private final ManagementService management;
    private final JsonMapper json = new JsonMapper();

    public MonthlyController(JdbcTemplate db, AuthService auth, ManagementService management, SchoolNotices notices) {
        this.notices=notices;

        this.db=db;
        this.auth=auth;
        this.management=management;
    }

    private CurrentUser admin(Authentication a) {
        var user=auth.current(a);
        management.admin(user);
        return user;
    }

    private static LocalDate first(String month) {
        if (!month.matches("2[0-9]{3}-(0[1-9]|1[0-2])")) throw ApiException.bad("対象月を選択してください。");
        return YearMonth.parse(month).atDay(1);
    }

    @GetMapping("/api/admin/monthly/classes")
    public Object classes(Authentication a) {
        admin(a);
        return Rows.query(db,"""
            SELECT class_id, class_name, grade, academic_year,department_name,major_name FROM classes WHERE is_active
            ORDER BY academic_year DESC, class_name
            """);
    }

    private Draft read(long id, LocalDate first) {
        return db.query("SELECT revision,slots::text FROM monthly_drafts WHERE class_id=? AND month_start=?",
            (rs,n)->new Draft(rs.getInt(1), Arrays.asList(json.readValue(rs.getString(2),Slot[].class))),
            id,first).stream().findFirst().orElse(new Draft(0,List.of()));
    }

    private List<Period> periods() {
        return db.query("SELECT period_no,start_time,end_time FROM periods ORDER BY period_no",
            (rs,n)->new Period(rs.getInt(1),rs.getObject(2,LocalTime.class),rs.getObject(3,LocalTime.class)));
    }

    private static final String LESSONS = """
        SELECT l.lesson_id,l.lesson_date AS date,l.period_no AS period,s.subject_name,u.display_name AS teacher,
          r.classroom_name AS room,l.delivery_mode='ONLINE' AS online,l.execution_status='CANCELLED' AS cancelled,
          l.is_makeup,l.course_id,l.teacher_id,l.classroom_id AS room_id,l.attendance_state,to_char(l.starts_at AT TIME ZONE 'Asia/Tokyo','HH24:MI') AS start,
          to_char(l.ends_at AT TIME ZONE 'Asia/Tokyo','HH24:MI') AS finish
        FROM lessons l JOIN courses c USING(course_id) JOIN subjects s USING(subject_id)
        JOIN teachers t ON t.teacher_id=l.teacher_id JOIN users u ON u.user_id=t.user_id
        LEFT JOIN classrooms r ON r.classroom_id=l.classroom_id
        WHERE l.lesson_date>=? AND l.lesson_date<?
        """;

    @GetMapping("/api/student/monthly")
    public Object student(Authentication a,@RequestParam String month) {
        var user=auth.current(a);
        if (!"STUDENT".equals(user.role())) throw ApiException.forbidden();
        var from=first(month);
        return Rows.query(db,LESSONS+"""
            AND c.is_active AND EXISTS (SELECT FROM course_students cs
             WHERE cs.course_id=c.course_id AND cs.student_id=? AND cs.valid_from<=l.lesson_date
             AND (cs.valid_until IS NULL OR cs.valid_until>l.lesson_date)) ORDER BY l.starts_at,l.lesson_id
            """,from,from.plusMonths(1),user.student());
    }

    @GetMapping("/api/admin/monthly/{id}/{month}")
    @Transactional(readOnly=true)
    public Map<String,Object> month(Authentication a,@PathVariable long id,@PathVariable String month) {
        admin(a);
        LocalDate from=first(month), until=from.plusMonths(1);
        var group=Rows.one(db,"SELECT class_name,department_name,grade,academic_year FROM classes WHERE class_id=? AND is_active",id);
        var courses=Rows.query(db,"""
            SELECT c.course_id,c.course_code,c.teacher_id,s.subject_name,st.type_name,
              c.required_numerator,c.required_denominator,term.starts_on,term.ends_on,
              (SELECT count(*) FROM course_students cs WHERE cs.course_id=c.course_id
                 AND cs.valid_from<? AND (cs.valid_until IS NULL OR cs.valid_until>?)) AS students,
              (SELECT count(*) FROM lessons l WHERE l.course_id=c.course_id AND l.lesson_date<?) AS uses,
              (SELECT l.classroom_id FROM lessons l JOIN classrooms r USING(classroom_id)
                WHERE l.course_id=c.course_id AND r.is_active AND l.execution_status<>'CANCELLED'
                GROUP BY l.classroom_id ORDER BY count(*) DESC,l.classroom_id LIMIT 1) AS room_id
            FROM courses c JOIN academic_terms term USING(term_id) JOIN subjects s USING(subject_id)
            JOIN subject_types st USING(subject_type_id)
            WHERE EXISTS (SELECT FROM course_class_periods g WHERE g.course_id=c.course_id AND g.class_id=?
                AND g.active_days && daterange(?,?,'[)'))
              AND c.is_active AND s.is_active AND term.starts_on<? AND term.ends_on>=?
            ORDER BY uses DESC,s.subject_name,c.course_code
            """,until,from,until,id,from,until,until,from);
        return Map.of("name",group.get("className"),"group",group,"courses",courses,"periods",periods(),
            "draft",read(id,from),"lessons",Rows.query(db,LESSONS+"""
                AND EXISTS (SELECT FROM course_class_periods g WHERE g.course_id=c.course_id
                  AND g.class_id=? AND g.active_days @> l.lesson_date) ORDER BY l.starts_at,l.lesson_id
                """,from,until,id),
            "events",Rows.query(db,"SELECT event_name,starts_on,ends_on,no_classes FROM calendar_events WHERE (class_id IS NULL OR class_id=?) AND starts_on<? AND ends_on>=? ORDER BY starts_on,event_id",id,until,from),
            "teachers",Rows.query(db,"SELECT teacher_id,display_name AS name FROM teachers JOIN users USING(user_id) WHERE teachers.is_active AND users.is_active ORDER BY display_name"),
            "rooms",Rows.query(db,"SELECT classroom_id AS room_id,classroom_name AS name FROM classrooms WHERE is_active ORDER BY classroom_name"),
            "defaults",Rows.query(db,"""
                SELECT tt.course_id,tt.day_of_week,tt.period_no,tt.classroom_id AS room_id
                FROM timetables tt JOIN courses c USING(course_id) JOIN classrooms r USING(classroom_id)
                WHERE EXISTS (SELECT FROM course_class_periods g WHERE g.course_id=c.course_id
                  AND g.class_id=? AND g.active_days && daterange(?,?,'[)')) AND tt.is_active AND r.is_active
                """,id,from,until));
    }

    private void lock(long id,LocalDate from,int revision,CurrentUser user) {
        Rows.one(db,"SELECT class_id FROM classes WHERE class_id=? AND is_active FOR UPDATE",id);
        db.update("INSERT INTO monthly_drafts(class_id,month_start,updated_by) VALUES (?,?,?) ON CONFLICT DO NOTHING",id,from,user.id());
        if (read(id,from).revision()!=revision)
            throw ApiException.conflict("STALE_MONTH","他の人が更新しました。再読み込みしてください。");
    }

    private void store(long id,LocalDate from,List<Slot> slots,CurrentUser user) {
        db.update("""
            UPDATE monthly_drafts SET slots=?::jsonb,revision=revision+1,updated_by=?,updated_at=now()
            WHERE class_id=? AND month_start=?
            """,json.writeValueAsString(slots),user.id(),id,from);
    }

    private void validate(long id, LocalDate from, List<Slot> slots) {
        if (slots==null || slots.size()>1000) throw ApiException.bad("下書きは1000件以内で指定してください。");
        var unique=new HashSet<String>();
        var times=periods();
        for (var s:slots) {
            if (s==null || s.date()==null || !s.date().withDayOfMonth(1).equals(from)
                || times.stream().noneMatch(p->p.number()==s.period()))
                throw ApiException.bad("日付または時限が対象外です。");
            if (!unique.add(s.date()+"/"+s.period()+"/"+s.courseId())) throw ApiException.bad("同じ授業が重複しています。");
            if (s.online() && s.roomId()!=null) throw ApiException.bad("Web授業では教室を空にしてください。");
            if (!Boolean.TRUE.equals(db.queryForObject("""
                SELECT EXISTS(SELECT FROM courses c JOIN subjects sub USING(subject_id)
                 JOIN academic_terms t USING(term_id) WHERE EXISTS (SELECT FROM course_class_periods g
                   WHERE g.course_id=c.course_id AND g.class_id=? AND g.active_days @> ?::date)
                 AND c.course_id=? AND c.is_active AND sub.is_active
                 AND ? BETWEEN t.starts_on AND t.ends_on)
                 AND EXISTS(SELECT FROM teachers JOIN users USING(user_id) WHERE teacher_id=? AND teachers.is_active AND users.is_active)
                 AND (?::bigint IS NULL OR EXISTS(SELECT FROM classrooms WHERE classroom_id=? AND is_active))
                """,Boolean.class,id,s.date(),Input.id(s.courseId()),s.date(),Input.id(s.teacherId()),
                s.roomId()==null?null:Input.id(s.roomId()),s.roomId()==null?null:Input.id(s.roomId()))))
                throw ApiException.bad(s.date()+" "+s.period()+"限の学期・クラス・担当・教室を確認してください。");
        }
    }

    @PutMapping("/api/admin/monthly/{id}/{month}")
    @Transactional
    public Draft save(Authentication a,@PathVariable long id,@PathVariable String month,@RequestBody Draft body) {
        var user=admin(a);
        var from=first(month);
        lock(id,from,body.revision(),user);
        validate(id,from,body.slots());
        store(id,from,body.slots(),user);
        return read(id,from);
    }

    @PostMapping("/api/admin/monthly/{id}/{month}/publish")
    @Transactional
    public Object publish(Authentication a,@PathVariable long id,@PathVariable String month,@RequestParam int revision) {
        var user=admin(a);
        var from=first(month);
        management.lockSchedule();
        lock(id,from,revision,user);
        var slots=read(id,from).slots();
        if(slots.isEmpty()) throw ApiException.bad("公開する下書きがありません。");
        validate(id,from,slots);
        List<Long> published=new ArrayList<>();
        var times=periods();
        for(var s:slots) {
            var p=times.stream().filter(x->x.number()==s.period()).findFirst().orElseThrow(ApiException::missing);
            published.add(add(user,s,p));
        }
        notices.published(user.id(),month,published);
        store(id,from,List.of(),user);
        return Map.of("added",slots.size());
    }

    private long add(CurrentUser user,Slot s,Period p) {
        var start=s.date().atTime(p.start()).atOffset(ZoneOffset.ofHours(9));
        var end=s.date().atTime(p.end()).atOffset(ZoneOffset.ofHours(9));
        String label=s.date()+" "+s.period()+"限　";
        var course=Input.id(s.courseId());
        Long room=s.roomId()==null?null:Input.id(s.roomId());
        boolean hasStudents = Boolean.TRUE.equals(db.queryForObject("""
            SELECT EXISTS (SELECT FROM course_students WHERE course_id=? AND valid_from<=?
                AND (valid_until IS NULL OR valid_until>?))
            """,Boolean.class,course,s.date(),s.date()));
        if (!hasStudents) throw ApiException.conflict("SLOT_CONFLICT",label+"履修者がいません。先に授業に学生を追加してください。");
        var data=new HashMap<String,Object>();
        data.put("lessonDate",s.date().toString());
        data.put("periodNo",Integer.toString(s.period()));
        data.put("startsAt",start.toString());
        data.put("endsAt",end.toString());
        data.put("courseId",s.courseId());
        data.put("teacherId",s.teacherId());
        if(room!=null) {
            data.put("classroomId",s.roomId());
            data.put("seatLayoutVersion",db.queryForObject("SELECT current_layout_version FROM classrooms WHERE classroom_id=?",Integer.class,room));
        }
        data.put("deliveryMode",s.online()?"ONLINE":"NORMAL");
        data.put("executionStatus","PLANNED");
        data.put("planTreatment","COUNT");
        data.put("isMakeup",false);
        try { return Input.id(management.save(user,"lessons",null,data).get("id")); }
        catch(ApiException e){
            if ("SLOT_CONFLICT".equals(e.code)) throw e;
            throw new ApiException(e.status,e.code,label+e.getMessage());
        }
    }

    @GetMapping("/api/admin/monthly/{id}/{month}/excel")
    public ResponseEntity<byte[]> excel(Authentication a,@PathVariable long id,@PathVariable String month) throws IOException {
        var data=month(a,id,month);
        return ResponseEntity.ok().header("Content-Disposition","attachment; filename=Attenda-"+id+"-"+month+".xlsx")
            .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
            .body(MonthlyWorkbook.write(first(month),data));
    }
}
