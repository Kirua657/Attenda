package com.attenda.backend.attendance;

import com.attenda.backend.notice.SchoolNotices;
import com.attenda.backend.attendance.AttendanceDtos.*;
import com.attenda.backend.auth.*;
import com.attenda.backend.common.*;
import java.time.Clock;
import org.springframework.security.core.Authentication;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
public class CorrectionRequests {
    private final SchoolNotices notices;
    private final AuthService auth;
    private final JdbcTemplate jdbc;
    private final AttendanceService service;
    private final Clock clock;

    public CorrectionRequests(AuthService auth, JdbcTemplate jdbc, AttendanceService service, Clock clock, SchoolNotices notices) {
        this.notices=notices;

        this.auth=auth; this.jdbc=jdbc; this.service=service; this.clock=clock;
    }

    @PostMapping("/api/student/attendances/{id}/requests")
    @Transactional
    public Map<String,String> submit(Authentication principal,
            @PathVariable long id, @RequestBody Map<String,Object> body) {
        var user = auth.current(principal);
        if (!"STUDENT".equals(user.role()) || user.studentId()==null) throw ApiException.forbidden();
        Input.fields(body,"reason","version","requestKind");
        String kind=body.containsKey("requestKind")?Input.text(body,"requestKind",20,true):"CORRECTION";
        // 特別欠席の申請は受け付けない（以前に出された申請は教員が差し戻す）
        if ("SPECIAL_ABSENCE".equals(kind)) throw ApiException.bad("特別欠席の申請は受け付けていません。");
        if (!java.util.Set.of("CORRECTION","APPROVED_ABSENCE").contains(kind))
            throw ApiException.bad("申請の種類を選んでください。");
        String reason=Input.text(body,"reason",1000,true);
        int version=Input.integer(body,"version",true);
        var row=Rows.one(jdbc,"""
            SELECT l.attendance_state, a.version FROM attendances a JOIN lessons l USING(lesson_id)
            WHERE a.attendance_id=? AND a.student_id=? FOR UPDATE OF a
            """,id,user.student());
        if (!"FINALIZED".equals(row.get("attendanceState")) || ((Number)row.get("version")).intValue()!=version)
            throw ApiException.conflict("STALE_VERSION","最新の確定記録を確認してから申請してください。");
        int saved=jdbc.update("""
            INSERT INTO correction_requests(attendance_id,submitted_by,submitted_at,reason,original_version,request_kind)
            VALUES (?,?,?,?,?,?) ON CONFLICT DO NOTHING
            """,id,user.id(),OffsetDateTime.now(clock),reason,version,kind);
        if (saved==0) throw ApiException.conflict("ALREADY_PENDING","この授業は申請中です。");
        return Map.of("state","PENDING");
    }

    @GetMapping("/api/teacher/correction-requests")
    public Object pending(Authentication principal, @RequestParam(required=false) Long lessonId) {
        var user = auth.current(principal);
        if (!user.admin() && (!"TEACHER".equals(user.role()) || user.teacherId()==null)) throw ApiException.forbidden();
        return Map.of("items", Rows.query(jdbc,"""
            SELECT r.request_id,r.attendance_id,r.submitted_at,r.reason,r.original_version,r.request_kind,
                l.lesson_id,l.lesson_date,l.period_no,sub.subject_name,s.student_no,u.display_name,a.version
            FROM correction_requests r JOIN attendances a USING(attendance_id)
            JOIN lessons l USING(lesson_id) JOIN courses c ON c.course_id=l.course_id
            JOIN subjects sub ON sub.subject_id=c.subject_id JOIN students s ON s.student_id=a.student_id
            JOIN users u ON u.user_id=s.user_id
            WHERE r.state='PENDING' AND (? OR l.teacher_id=?) AND (?::bigint IS NULL OR l.lesson_id=?)
            ORDER BY r.request_id
            """,user.admin(),user.admin()?0L:Long.parseLong(user.teacherId()),lessonId,lessonId));
    }

    @PostMapping("/api/teacher/correction-requests/{id}/resolve")
    @Transactional
    public Roster resolve(Authentication principal, @PathVariable long id,
                          @RequestBody Map<String,Object> body) {
        var user = auth.current(principal);
        Input.fields(body,"decision","response","statusCode","isLate","isEarlyLeave","leftAt","version","remarks");
        String decision=Input.text(body,"decision",10,true);
        String response=Input.text(body,"response",1000,true);
        int version=Input.integer(body,"version",true);
        var request=Rows.one(jdbc,"""
            SELECT r.state,r.request_kind,a.attendance_id,a.lesson_id,l.teacher_id,a.version
            FROM correction_requests r JOIN attendances a USING(attendance_id) JOIN lessons l USING(lesson_id)
            WHERE r.request_id=? FOR UPDATE OF r,l
            """,id);
        if (!user.admin() && (!"TEACHER".equals(user.role()) || !Objects.equals(request.get("teacherId"),user.teacherId())))
            throw ApiException.forbidden();
        if (!"PENDING".equals(request.get("state")) || ((Number)request.get("version")).intValue()!=version)
            throw ApiException.conflict("STALE_REQUEST","記録が更新されました。再読み込みして確認してください。");
        long lesson=Input.id(request.get("lessonId"));
        Roster result;
        if ("APPROVED".equals(decision)) {
            if ("SPECIAL_ABSENCE".equals(request.get("requestKind")))
                throw ApiException.bad("特別欠席の申請は承認できません。差し戻してください。");
            if (!"CORRECTION".equals(request.get("requestKind")) && !Objects.equals(request.get("requestKind"),body.get("statusCode")))
                throw ApiException.bad("承認する欠席区分が申請と一致しません。種類が異なるときは差し戻してください。");
            result=service.correct(user, Input.id(request.get("attendanceId")),
                new Correction(Input.text(body,"statusCode",20,true),Input.bool(body,"isLate",true),
                    Input.bool(body,"isEarlyLeave",true),Input.time(body,"leftAt",false),response,version,
                    Input.text(body,"remarks",2000,false)));
        } else if ("RETURNED".equals(decision)) {
            result=service.roster(user,lesson);
        } else throw ApiException.bad("申請への対応を選択してください。");
        jdbc.update("""
            UPDATE correction_requests SET state=?,response=?,decided_at=?,decided_by=? WHERE request_id=?
            """,decision,response,OffsetDateTime.now(clock),user.id(),id);
        notices.decided(user.id(),id,decision);
        return result;
    }
}
