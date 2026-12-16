package com.attenda.backend.admin;

import com.attenda.backend.auth.*;
import com.attenda.backend.common.*;
import java.time.LocalDate;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/operations")
public class OperationsController {
    private final JdbcTemplate db;
    private final AuthService auth;
    private final ManagementService service;
    public OperationsController(JdbcTemplate db,AuthService auth,ManagementService service){
        this.db=db;this.auth=auth;this.service=service;
    }
    private CurrentUser admin(Authentication a){
        var user=auth.current(a);
        service.admin(user);
        return user;
    }

    @GetMapping("/report")
    public Object report(Authentication a){
        admin(a);
        return Map.of("activity",Rows.query(db,"""
            SELECT a.activity_id,a.recorded_at,u.display_name,a.resource_label,a.target_id,a.operation
            FROM admin_activity a JOIN users u ON a.actor_id=u.user_id ORDER BY a.activity_id DESC LIMIT 50
            """),"issues",Rows.query(db,"""
            SELECT 'lessons' AS resource,'教室未設定' AS issue,l.lesson_date::text || ' ' || s.subject_name AS label
            FROM lessons l JOIN courses c USING(course_id) JOIN subjects s USING(subject_id)
            WHERE c.is_active AND l.classroom_id IS NULL AND l.delivery_mode='NORMAL' AND l.execution_status='PLANNED'
            UNION ALL
            SELECT 'courses','予定時限数が未設定、または登録数と不一致',c.course_code || ' ' || s.subject_name
            FROM courses c JOIN subjects s USING(subject_id) WHERE c.is_active AND
            (c.planned_total_periods=0 OR c.planned_total_periods<>(SELECT count(*) FROM lessons l WHERE l.course_id=c.course_id
                AND NOT (l.is_makeup AND l.makeup_for_lesson_id IS NOT NULL)))
            UNION ALL
            SELECT 'course-students','履修者なし',c.course_code || ' ' || s.subject_name
            FROM courses c JOIN subjects s USING(subject_id) WHERE c.is_active AND NOT EXISTS
              (SELECT FROM course_students cs WHERE cs.course_id=c.course_id)
            ORDER BY 2,3
            """));
    }

    @GetMapping("/candidates/{source}")
    public Object candidates(Authentication a,@PathVariable long source){
        admin(a);
        return Rows.query(db,"""
            SELECT m.membership_id,m.student_id,m.attendance_no,s.student_no,u.display_name,m.valid_from,m.valid_until
            FROM class_memberships m JOIN classes c USING(class_id) JOIN students s USING(student_id) JOIN users u USING(user_id)
            WHERE m.class_id=? AND c.is_active AND u.is_active AND m.valid_from<make_date(c.academic_year+1,4,1)
              AND (m.valid_until IS NULL OR m.valid_until=make_date(c.academic_year+1,4,1))
              AND NOT EXISTS (SELECT FROM class_memberships f WHERE f.student_id=m.student_id AND f.valid_from>=make_date(c.academic_year+1,4,1))
            ORDER BY m.attendance_no
            """,source);
    }

    public record Transfer(long source,long target,int year,List<Member> members) {}
    public record Member(long membershipId,long studentId,int attendanceNo) {}

    @PostMapping("/promote")
    @Transactional
    public Object promote(Authentication a,@RequestBody Transfer request){
        var user=admin(a);
        if(request.members()==null || request.members().isEmpty() || request.members().size()>500)
            throw ApiException.bad("進級対象を1～500人選んでください。");
        service.lockSchedule();
        if(request.year()<2001 || request.year()>2200)throw ApiException.bad("進級年度を確認してください。");
        var next=LocalDate.of(request.year(),4,1);
        if(!Boolean.TRUE.equals(db.queryForObject("""
            SELECT EXISTS(SELECT FROM classes s JOIN classes t ON t.academic_year=s.academic_year+1 AND t.grade=s.grade+1
              WHERE s.class_id=? AND t.class_id=? AND t.academic_year=? AND s.is_active AND t.is_active)
            """,Boolean.class,request.source(),request.target(),request.year())))throw ApiException.bad("翌年度の進級先クラスを選んでください。");
        for(var member:request.members()){
            if(member==null)throw ApiException.bad("学生を選んでください。");
            var old=service.get(user,"class-memberships",member.membershipId());
            if(Input.id(old.get("classId"))!=request.source() || Input.id(old.get("studentId"))!=member.studentId()
                || ((Number)old.get("attendanceNo")).intValue()!=member.attendanceNo()
                || !((LocalDate)old.get("validFrom")).isBefore(next)
                || (old.get("validUntil")!=null && !next.equals(old.get("validUntil")))
                || !Boolean.TRUE.equals(db.queryForObject("SELECT u.is_active FROM students s JOIN users u USING(user_id) WHERE student_id=? FOR UPDATE OF u",Boolean.class,member.studentId())))
                throw ApiException.conflict("STALE_MEMBERSHIP","所属が変わりました。対象者を再確認してください。");
            if(old.get("validUntil")==null)service.save(user,"class-memberships",member.membershipId(),
                Map.of("etag",old.get("etag"),"validUntil",next.toString()));
            service.save(user,"class-memberships",null,Map.of("classId",Long.toString(request.target()),
                "studentId",Long.toString(member.studentId()),"attendanceNo",member.attendanceNo(),"validFrom",next.toString()));
        }
        return Map.of("count",request.members().size());
    }
}
