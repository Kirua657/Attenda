package com.attenda.backend.admin;

import java.util.*;
import com.attenda.backend.auth.AuthService;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin")
public class ManagementController {
    private final AuthService auth;private final ManagementService service;
    public ManagementController(AuthService auth,ManagementService service){this.auth=auth;this.service=service;}
    @GetMapping("/resources") Object schema(Authentication a){return Map.of("items",service.schema(auth.current(a)));}
    @GetMapping("/{resource}") Object list(Authentication a,@PathVariable String resource,@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="50") int pageSize,@RequestParam(defaultValue="") String q,@RequestParam(defaultValue="") String classId){return service.list(auth.current(a),resource,page,pageSize,q,classId);}
    @GetMapping("/{resource}/{id}") Object get(Authentication a,@PathVariable String resource,@PathVariable long id){return service.get(auth.current(a),resource,id);}
    @PostMapping("/{resource}") @ResponseStatus(HttpStatus.CREATED) Object create(Authentication a,@PathVariable String resource,@RequestBody Map<String,Object> body){return service.save(auth.current(a),resource,null,body);}
    @PatchMapping("/{resource}/{id}") Object update(Authentication a,@PathVariable String resource,@PathVariable long id,@RequestBody Map<String,Object> body){return service.save(auth.current(a),resource,id,body);}
    @DeleteMapping("/lessons/{id}") @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteLesson(Authentication authentication, @PathVariable long id, @RequestParam String etag) {
        service.deleteLesson(auth.current(authentication), id, etag);
    }
    @DeleteMapping("/classrooms/{id}") @ResponseStatus(HttpStatus.NO_CONTENT) void deleteClassroom(Authentication a,@PathVariable long id){service.deleteClassroom(auth.current(a),id);}
    @PostMapping("/course-students/from-class") Object fromClass(Authentication a,@RequestBody Map<String,Object> body){return service.fromClass(auth.current(a),body);}
}
