package com.attenda.backend.attendance;

import com.attenda.backend.auth.AuthService;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/** 担任向けの閲覧専用API（/api/teacher/** は教員と管理者だけが呼べる）。 */
@RestController
public class HomeroomController {
    private final HomeroomService homeroom;private final AuthService auth;
    public HomeroomController(HomeroomService homeroom,AuthService auth){this.homeroom=homeroom;this.auth=auth;}
    @GetMapping("/api/teacher/homeroom") Object overview(Authentication a){return homeroom.overview(auth.current(a));}
    @GetMapping("/api/teacher/homeroom/classes/{id}") Object classSummary(Authentication a,@PathVariable long id,@RequestParam(defaultValue="") String termId){return homeroom.classSummary(auth.current(a),id,termId);}
    @GetMapping("/api/teacher/homeroom/students/{id}") Object student(Authentication a,@PathVariable long id,@RequestParam(defaultValue="") String termId){return homeroom.student(auth.current(a),id,termId);}
}
