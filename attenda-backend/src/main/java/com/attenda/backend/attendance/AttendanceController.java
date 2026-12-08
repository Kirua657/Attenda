package com.attenda.backend.attendance;

import java.time.Clock;
import java.util.Map;
import com.attenda.backend.common.Input;
import com.attenda.backend.common.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.dao.DataAccessException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.time.LocalDate;
import java.time.ZoneId;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import com.attenda.backend.auth.AuthService;
import com.attenda.backend.auth.BrowserIdentity;
import static com.attenda.backend.attendance.AttendanceDtos.*;

@RestController
public class AttendanceController {
    private static final Logger log = LoggerFactory.getLogger(AttendanceController.class);
    private final AuthService auth;
    private final AttendanceService service;
    private final Clock clock;
    private final AttendanceVerification verification;
    public AttendanceController(AuthService auth, AttendanceService service, Clock clock, AttendanceVerification verification) {
        this.auth=auth; this.service=service; this.clock=clock; this.verification=verification;
    }
    private LocalDate day(LocalDate date) { return date==null?LocalDate.now(clock.withZone(ZoneId.of("Asia/Tokyo"))):date; }
    @GetMapping("/api/student/lessons") Items<Lesson> student(Authentication a, @RequestParam(required=false) LocalDate date) { return new Items<>(service.studentLessons(auth.current(a),day(date))); }
    @GetMapping("/api/teacher/lessons/unfinished")
    Items<Lesson> unfinished(Authentication a) { return new Items<>(service.unfinished(auth.current(a))); }
    @GetMapping("/api/teacher/lessons") Items<Lesson> teacher(Authentication a, @RequestParam(required=false) LocalDate date) { return new Items<>(service.teacherLessons(auth.current(a),day(date))); }
    @GetMapping("/api/teacher/lessons/{id}/roster") Roster roster(Authentication a,@PathVariable long id) { return service.roster(auth.current(a),id); }
    @PostMapping("/api/teacher/lessons/{id}/open") Qr open(Authentication a,@PathVariable long id,@RequestBody Map<String,Object> r) {
        Input.fields(r,"expiresInSeconds","attendanceBaseAt","lateAfterAt","absentAfterAt","earlyLeaveBeforeAt","reason");
        return service.open(auth.current(a),id,new OpenRequest(Input.integer(r,"expiresInSeconds",true),Input.time(r,"attendanceBaseAt",false),Input.time(r,"lateAfterAt",false),Input.time(r,"absentAfterAt",false),Input.time(r,"earlyLeaveBeforeAt",false),Input.text(r,"reason",255,false)),r.keySet());
    }
    @PostMapping("/api/teacher/lessons/{id}/qr/current")
    Qr currentQr(Authentication a, @PathVariable long id) { return service.currentQr(auth.current(a),id); }
    @PostMapping("/api/student/attendances") @ResponseStatus(HttpStatus.CREATED)
    Registration register(Authentication a, @RequestBody RegisterRequest r,
        @CookieValue(name = BrowserIdentity.COOKIE, required = false) String browserCookie) {
        var user = auth.current(a);
        try {
            return service.register(user, r, browserCookie);
        } catch (ApiException e) {
            if (user.studentId() != null) {
                try {
                    verification.recordRejected(user.student(), r.qrToken(), browserCookie, e.code);
                } catch (DataAccessException logFailure) {
                    log.warn("QR registration rejection could not be recorded ({})", e.code);
                }
            }
            throw e;
        }
    }
    @PostMapping("/api/teacher/lessons/{id}/close") Roster close(Authentication a,@PathVariable long id) { return service.close(auth.current(a),id); }
    @PostMapping("/api/teacher/lessons/{id}/finalize") Roster finalizeLesson(Authentication a,@PathVariable long id,@RequestBody(required=false) Map<String,Object> body) {
        return service.finalizeLesson(auth.current(a),id, body == null ? null : Input.text(body,"revision",64,true));
    }
    @PostMapping("/api/teacher/lessons/{id}/record-past")
    Roster recordPast(Authentication a,@PathVariable long id,@RequestBody Map<String,Object> body) {
        Input.fields(body,"reason");
        return service.recordPast(auth.current(a),id,Input.text(body,"reason",240,true));
    }
    @PostMapping("/api/teacher/attendances/{id}/verify")
    Roster verify(Authentication a, @PathVariable long id, @RequestBody Map<String,Object> r) {
        Input.fields(r,"reason");
        return service.verify(auth.current(a), id, Input.text(r,"reason",500,true));
    }
    @PatchMapping("/api/teacher/attendances/{id}") Roster correct(Authentication a,@PathVariable long id,@RequestBody Map<String,Object> r) {
        if(r.containsKey("registeredAt")) throw new ApiException(HttpStatus.BAD_REQUEST,"REGISTERED_AT_IMMUTABLE","初回登録時刻は変更できません。");
        Input.fields(r,"statusCode","isLate","isEarlyLeave","leftAt","remarks","reason","version");
        return service.correct(auth.current(a),id,new Correction(Input.text(r,"statusCode",20,true),Input.bool(r,"isLate",true),Input.bool(r,"isEarlyLeave",true),Input.time(r,"leftAt",false),Input.text(r,"reason",1000,true),Input.integer(r,"version",true),Input.text(r,"remarks",2000,false)));
    }
}
