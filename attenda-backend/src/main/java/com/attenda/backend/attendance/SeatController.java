package com.attenda.backend.attendance;

import java.util.Map;
import com.attenda.backend.auth.AuthService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
public class SeatController {
    private final AuthService auth;private final SeatService seats;
    public SeatController(AuthService auth,SeatService seats){this.auth=auth;this.seats=seats;}
    @GetMapping("/api/admin/seat-options")
    Object options(Authentication a,@RequestParam java.time.LocalDate date){return seats.options(auth.current(a),date);}
    @GetMapping("/api/admin/lessons/{id}/seat-sources")
    Object sources(Authentication a,@PathVariable long id){return seats.sources(auth.current(a),id);}
    @GetMapping("/api/teacher/lessons/{id}/seats") Object view(Authentication a,@PathVariable long id){return seats.view(auth.current(a),id);}
    @GetMapping("/api/admin/lessons/{id}/seats") Object adminView(Authentication a,@PathVariable long id){return seats.view(auth.current(a),id);}
    @PutMapping("/api/teacher/lessons/{id}/seat-assignments") Object teacherAssign(Authentication a,@PathVariable long id,@RequestBody Map<String,Object> body){return seats.assign(auth.current(a),id,body);}
    @GetMapping("/api/teacher/lessons/{id}/seat-sources") Object teacherSources(Authentication a,@PathVariable long id){return seats.sources(auth.current(a),id);}
    @PostMapping("/api/teacher/lessons/{id}/seat-moves") Object move(Authentication a,@PathVariable long id,@RequestBody Map<String,Object> body){return seats.move(auth.current(a),id,body);}
    @PutMapping("/api/admin/lessons/{id}/seat-assignments") Object assign(Authentication a,@PathVariable long id,@RequestBody Map<String,Object> body){return seats.assign(auth.current(a),id,body);}
    @GetMapping("/api/admin/classrooms/{id}/layouts") Object layouts(Authentication a,@PathVariable long id){return seats.layouts(auth.current(a),id);}
    @PutMapping("/api/admin/classrooms/{id}/current-layout") Object current(Authentication a,@PathVariable long id,@RequestBody Map<String,Object> body){return seats.setCurrentLayout(auth.current(a),id,body);}
    @PostMapping("/api/admin/classrooms/{id}/layouts") @ResponseStatus(HttpStatus.CREATED) Object create(Authentication a,@PathVariable long id,@RequestBody Map<String,Object> body){return seats.createLayout(auth.current(a),id,body);}
}
