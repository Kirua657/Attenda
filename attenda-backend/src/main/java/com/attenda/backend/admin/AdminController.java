package com.attenda.backend.admin;

import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import com.attenda.backend.auth.AuthService;
import com.attenda.backend.common.ApiException;

@RestController
public class AdminController {
    private final AuthService auth;
    private final JdbcTemplate jdbc;
    public AdminController(AuthService auth,JdbcTemplate jdbc) { this.auth=auth;this.jdbc=jdbc; }
    @GetMapping("/api/admin/overview") Map<String,Object> overview(Authentication a) {
        if(!auth.current(a).admin()) throw ApiException.forbidden();
        return Map.of("studentCount",jdbc.queryForObject("SELECT count(*) FROM students",Long.class),
            "courseCount",jdbc.queryForObject("SELECT count(*) FROM courses",Long.class),
            "lessonCount",jdbc.queryForObject("SELECT count(*) FROM lessons",Long.class));
    }
}
