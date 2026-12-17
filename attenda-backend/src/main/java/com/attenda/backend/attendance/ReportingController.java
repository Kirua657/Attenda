package com.attenda.backend.attendance;

import java.time.LocalDate;
import com.attenda.backend.auth.AuthService;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
public class ReportingController {
    private final AuthService auth;private final ReportingService reports;
    public ReportingController(AuthService auth,ReportingService reports){this.auth=auth;this.reports=reports;}
    @GetMapping("/api/student/courses") Object ownCourses(Authentication a){return reports.courses(auth.current(a),true);}
    @GetMapping("/api/teacher/courses") Object courses(Authentication a){return reports.courses(auth.current(a),false);}
    @GetMapping("/api/teacher/courses/{id}/students") Object students(Authentication a,@PathVariable long id){return reports.rosterForCourse(auth.current(a),id);}
    @GetMapping("/api/student/attendance-alerts") Object ownAlerts(Authentication a){return reports.alerts(auth.current(a));}
    @GetMapping("/api/teacher/attendance-alerts") Object alerts(Authentication a){return reports.alerts(auth.current(a));}
    @GetMapping("/api/student/courses/{id}/summary") Object ownSummary(Authentication a,@PathVariable long id){return reports.summary(auth.current(a),id,null);}
    @GetMapping("/api/teacher/courses/{id}/students/{studentId}/summary") Object summary(Authentication a,@PathVariable long id,@PathVariable long studentId){return reports.summary(auth.current(a),id,studentId);}
    @GetMapping("/api/student/attendances") Object ownHistory(Authentication a,@RequestParam(required=false) Long courseId,@RequestParam(required=false) LocalDate from,@RequestParam(required=false) LocalDate until,@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="50") int pageSize){return reports.history(auth.current(a),true,courseId,null,from,until,page,pageSize);}
    @GetMapping("/api/teacher/attendances/students")
    Object historyStudents(Authentication a) { return reports.historyStudents(auth.current(a)); }

    @GetMapping("/api/teacher/attendances/lessons")
    Object lessons(Authentication a, @RequestParam(required=false) Long courseId,
            @RequestParam(required=false) LocalDate from, @RequestParam(required=false) LocalDate until,
            @RequestParam(defaultValue="1") int page) {
        return reports.lessonHistory(auth.current(a),courseId,from,until,page);
    }

    @GetMapping("/api/teacher/attendances") Object history(Authentication a,@RequestParam(required=false) Long courseId,@RequestParam(required=false) Long studentId,@RequestParam(required=false) LocalDate from,@RequestParam(required=false) LocalDate until,@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="50") int pageSize){return reports.history(auth.current(a),false,courseId,studentId,from,until,page,pageSize);}
    @GetMapping("/api/teacher/attendances/{id}/history") Object audit(Authentication a,@PathVariable long id){return reports.audit(auth.current(a),id);}
}
