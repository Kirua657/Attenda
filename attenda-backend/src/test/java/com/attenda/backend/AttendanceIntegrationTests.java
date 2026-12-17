package com.attenda.backend;

import com.attenda.backend.attendance.AttendanceVerification;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;

/** PostgreSQLの専用 *_test DBで、HTTP・セッション・SQL保存をまとめて検証する。 */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT, properties={
    "spring.profiles.active=dev", "ATTENDA_DEV_PASSWORD=Automated-fixture-only-123!",
    "attenda.guard.checks-enabled=false"
})
@Import(AttendanceIntegrationTests.TimeConfig.class)
class AttendanceIntegrationTests {
    static final Instant BASE=Instant.parse("2026-10-20T01:00:00Z");
    @DynamicPropertySource
    static void requireDedicatedDatabase(DynamicPropertyRegistry registry) {
        String url=System.getenv("DB_URL");
        if(url==null || !url.matches("jdbc:postgresql://[^/]+/[^?]+_test(?:\\?.*)?"))
            throw new IllegalStateException("DB_URLに専用の末尾_testのDBを指定してください。テスト用データの投入前に停止しました。");
        registry.add("spring.datasource.url", () -> url);
    }
    @TestConfiguration(proxyBeanMethods=false)
    static class TimeConfig { @Bean @Primary TestClock testClock() { return new TestClock(); } }
    static class TestClock extends Clock {
        final AtomicReference<Instant> value=new AtomicReference<>(BASE);
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return Clock.fixed(instant(),zone); }
        @Override public Instant instant() { return value.get(); }
        void advance(long seconds) { value.updateAndGet(i->i.plusSeconds(seconds)); }
    }
    @Autowired JdbcTemplate jdbc;
    @Autowired Environment env;
    @Autowired TestClock clock;
    @Autowired AttendanceVerification verification;
    @Autowired com.attenda.backend.notice.SchoolNotices schoolNotices;
    final JsonMapper json=new JsonMapper();
    long lesson;
    Client teacher, a, b;
    class Client {
        final HttpClient http=HttpClient.newBuilder().cookieHandler(new CookieManager(null,CookiePolicy.ACCEPT_ALL)).build();
        HttpResponse<String> call(String method,String path,Object body,boolean csrf) throws Exception {
            HttpRequest.Builder req=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+env.getProperty("local.server.port")+path));
            if(csrf) {
                JsonNode token=node(call("GET","/api/auth/csrf",null,false));
                req.header(token.path("headerName").asText(),token.path("token").asText());
            }
            String content=body==null?"":body instanceof String s?s:json.writeValueAsString(body);
            if(body!=null) req.header("Content-Type",body instanceof String?"application/x-www-form-urlencoded":"application/json");
            req.method(method,HttpRequest.BodyPublishers.ofString(content));
            return http.send(req.build(),HttpResponse.BodyHandlers.ofString());
        }
        Client login(String id) throws Exception {
            assertEquals(200,call("POST","/api/auth/login","loginId="+id+"&password=Automated-fixture-only-123%21",true).statusCode());
            return this;
        }
    }
    JsonNode node(HttpResponse<String> response) { return json.readTree(response.body()); }
    String path(String action) { return "/api/teacher/lessons/"+lesson+"/"+action; }
    Map<String,Object> rule() { return Map.of("expiresInSeconds",60,"attendanceBaseAt",BASE.toString(),"lateAfterAt",BASE.plusSeconds(20).toString(),"reason","検証用の初期基準"); }
    JsonNode open() throws Exception { var r=teacher.call("POST",path("open"),rule(),true); assertEquals(200,r.statusCode(),r.body()); return node(r); }
    HttpResponse<String> register(Client client,String token) throws Exception { return client.call("POST","/api/student/attendances",Map.of("qrToken",token),true); }
    Map<String,String> revision() throws Exception { return Map.of("revision",roster().path("revision").asText()); }
    JsonNode roster() throws Exception { return node(teacher.call("GET",path("roster"),null,false)); }
    @BeforeEach void setup() throws Exception {
        assertTrue(jdbc.queryForObject("SELECT current_database()",String.class).endsWith("_test"),"統合テストは専用の末尾_testのDBで実行してください。");
        clock.value.set(BASE);
        long unique=jdbc.queryForObject("SELECT nextval(pg_get_serial_sequence('lessons','lesson_id'))",Long.class);
        OffsetDateTime start=BASE.atOffset(ZoneOffset.UTC).minusMinutes(1).plusNanos(unique*1_000);
        lesson=jdbc.queryForObject("""
            INSERT INTO lessons(course_id,teacher_id,period_no,lesson_date,starts_at,ends_at,delivery_mode,execution_status,is_makeup,attendance_state,late_after_at,plan_treatment)
            SELECT course_id,teacher_id,1,'2026-10-20',?,?,'NORMAL','PLANNED',false,'NOT_STARTED',?,'COUNT'
            FROM courses WHERE course_code='DEV-C1' RETURNING lesson_id
            """,Long.class,start,BASE.atOffset(ZoneOffset.UTC).plusHours(1),BASE.atOffset(ZoneOffset.UTC).plusSeconds(20));
        teacher=new Client().login("teacher-demo"); a=new Client().login("student-a"); b=new Client().login("student-b");
    }
    @Test void adminCanDeleteUnstartedLessonAndItsSeatAssignments() throws Exception {
        Client admin = new Client().login("admin-demo");
        String url = "/api/admin/lessons/" + lesson;
        long seat = jdbc.queryForObject("SELECT min(seat_id) FROM seats", Long.class);
        jdbc.update("""
            UPDATE lessons SET classroom_id=(SELECT classroom_id FROM seats WHERE seat_id=?),
                seat_layout_version=(SELECT layout_version FROM seats WHERE seat_id=?) WHERE lesson_id=?
            """, seat, seat, lesson);
        jdbc.update("""
            INSERT INTO seat_assignments (lesson_id, student_id, seat_id)
            SELECT ?, student_id, ? FROM students JOIN users USING(user_id) WHERE login_id='student-a'
            """, lesson, seat);
        String etag = node(admin.call("GET", url, null, false)).path("etag").asText();
        assertEquals(403, teacher.call("DELETE", url + "?etag=" + etag, null, true).statusCode());
        assertEquals(409, admin.call("DELETE", url + "?etag=stale", null, true).statusCode());
        assertEquals(204, admin.call("DELETE", url + "?etag=" + etag, null, true).statusCode());
        assertEquals(404, admin.call("GET", url, null, false).statusCode());
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM seat_assignments WHERE lesson_id=?", Integer.class, lesson));
        assertEquals(1, jdbc.queryForObject(
            "SELECT count(*) FROM admin_activity WHERE target_id=? AND resource_label='実施授業' AND operation='削除'",
            Integer.class, lesson));
    }

    @Test void adminCannotDeleteLessonOnceAttendanceHasOpened() throws Exception {
        open();
        Client admin = new Client().login("admin-demo");
        String url = "/api/admin/lessons/" + lesson;
        String etag = node(admin.call("GET", url, null, false)).path("etag").asText();
        assertEquals(409, admin.call("DELETE", url + "?etag=" + etag, null, true).statusCode());
        assertEquals(200, admin.call("GET", url, null, false).statusCode());
    }

    @Test void fortyIndependentSessionsRegisterAndRetryWithoutDuplicateAttendance() throws Exception {
        long course=jdbc.queryForObject("""
            INSERT INTO courses(course_code,subject_id,term_id,class_id,teacher_id,planned_total_periods,required_numerator,
                required_denominator,late_conversion_count,early_conversion_count,is_active)
            SELECT 'UT-BURST',subject_id,term_id,class_id,teacher_id,1,2,3,3,3,true FROM courses WHERE course_code='DEV-C1'
            RETURNING course_id
            """,Long.class);
        jdbc.update("UPDATE lessons SET course_id=? WHERE lesson_id=?",course,lesson);
        var clients=new java.util.ArrayList<Client>();
        for(int i=0;i<40;i++){
            String login="ut-burst-"+i;
            long uid=jdbc.queryForObject("""
                INSERT INTO users(login_id,password_hash,display_name,role,is_active,created_at,updated_at)
                SELECT ?,password_hash,?,'STUDENT',true,now(),now() FROM users WHERE login_id='student-a' RETURNING user_id
                """,Long.class,login,login);
            long sid=jdbc.queryForObject("INSERT INTO students(user_id,student_no,student_state) VALUES(?,?,'ACTIVE') RETURNING student_id",Long.class,uid,login);
            jdbc.update("INSERT INTO course_students(course_id,student_id,valid_from,assignment_source) VALUES(?,?,'2026-10-01','INDIVIDUAL')",course,sid);
            clients.add(new Client().login(login));
        }
        String token=open().path("qrPayload").asText();
        var start=new java.util.concurrent.CountDownLatch(1);
        var ready=new java.util.concurrent.CountDownLatch(40);
        try(var pool=java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor()){
            var registrations=clients.stream().map(client->pool.submit(()->{
                ready.countDown();start.await();return register(client,token);
            })).toList();
            boolean waiting=ready.await(10,java.util.concurrent.TimeUnit.SECONDS);
            long before=System.nanoTime();
            start.countDown();
            assertTrue(waiting);
            for(var registration:registrations){
                var response=registration.get(30,java.util.concurrent.TimeUnit.SECONDS);
                assertEquals(201,response.statusCode(),response.body());
            }
            System.out.println("Burst 40/40 in "+(System.nanoTime()-before)/1_000_000+" ms");
        }
        assertEquals(409,register(clients.get(0),token).statusCode());
        verification.checkPending();
        assertEquals(40,jdbc.queryForObject("SELECT count(*) FROM attendances WHERE lesson_id=?",Integer.class,lesson));
        assertEquals(40,jdbc.queryForObject("SELECT count(*) FROM attendance_verification_logs WHERE lesson_id=? AND check_state='CLEAR'",Integer.class,lesson));
    }
    @Test void promotionIsRestrictedAtomicAndRetainsOriginalMembership() throws Exception {
        var admin=new Client().login("admin-demo");
        var base="/api/admin/operations";
        assertEquals(403,a.call("GET",base+"/report",null,false).statusCode());
        long source=jdbc.queryForObject("INSERT INTO classes(academic_year,class_name,grade,is_active) VALUES(2032,'UT-A',1,true) RETURNING class_id",Long.class);
        long target=jdbc.queryForObject("INSERT INTO classes(academic_year,class_name,grade,is_active) VALUES(2033,'UT-B',2,true) RETURNING class_id",Long.class);
        long student=jdbc.queryForObject("INSERT INTO users(login_id,password_hash,display_name,role,is_active,created_at,updated_at) VALUES('ut-rollover','unused','UT','STUDENT',true,now(),now()) RETURNING user_id",Long.class);
        long sid=jdbc.queryForObject("INSERT INTO students(user_id,student_no,student_state) VALUES(?,'UT-ROLL','ACTIVE') RETURNING student_id",Long.class,student);
        long mid=jdbc.queryForObject("INSERT INTO class_memberships(student_id,class_id,attendance_no,valid_from) VALUES(?,?,1,'2032-04-01') RETURNING membership_id",Long.class,sid,source);
        var selected=Map.of("studentId",Long.toString(sid),"membershipId",Long.toString(mid),"attendanceNo",1);
        var promotion=Map.of("source",Long.toString(source),"target",Long.toString(target),"year",2033,"members",java.util.List.of(selected));
        assertEquals(1,node(admin.call("GET",base+"/candidates/"+source,null,false)).size());
        assertEquals(403,teacher.call("POST",base+"/promote",promotion,true).statusCode());
        var bad=Map.of("source",source,"target",target,"year",2033,"members",java.util.List.of(selected,selected));
        assertEquals(409,admin.call("POST",base+"/promote",bad,true).statusCode());
        assertNull(jdbc.queryForObject("SELECT valid_until FROM class_memberships WHERE membership_id=?",String.class,mid));
        var response=admin.call("POST",base+"/promote",promotion,true);
        assertEquals(200,response.statusCode(),response.body());
        assertEquals("2033-04-01",jdbc.queryForObject("SELECT valid_until::text FROM class_memberships WHERE membership_id=?",String.class,mid));
        assertEquals(0,node(admin.call("GET",base+"/candidates/"+source,null,false)).size());
        assertTrue(node(admin.call("GET",base+"/report",null,false)).path("activity").size()>=2);
    }
    @Test void monthlyDraftIsPrivateAndPublicationIsAtomic() throws Exception {
        var admin=new Client().login("admin-demo");
        var id=jdbc.queryForMap("SELECT class_id,course_id,teacher_id FROM courses WHERE course_code='DEV-C1'");
        String url="/api/admin/monthly/"+id.get("class_id")+"/2026-11";
        String mine="/api/student/monthly?month=2026-11";
        assertEquals(403,a.call("GET",url,null,false).statusCode());
        var initial=admin.call("GET",url,null,false);
        assertEquals(200,initial.statusCode(),initial.body());
        int rev=node(initial).path("draft").path("revision").asInt();
        int before=node(a.call("GET",mine,null,false)).size();
        String date=jdbc.queryForObject("""
            SELECT d::date::text FROM generate_series(date '2026-11-01',date '2026-11-30','1 day') d
            WHERE NOT EXISTS (SELECT FROM lessons WHERE lesson_date=d::date) LIMIT 1
            """,String.class);
        var slot=Map.of("date",date,"period",1,"courseId",id.get("course_id").toString(),
            "teacherId",id.get("teacher_id").toString(),"online",true);
        var save=Map.of("revision",rev,"slots",java.util.List.of(slot));
        var res=admin.call("PUT",url,save,true);
        assertEquals(200,res.statusCode(),res.body());
        assertEquals(409,admin.call("PUT",url,save,true).statusCode());
        assertEquals(before,node(a.call("GET",mine,null,false)).size());
        var pub=admin.call("POST",url+"/publish?revision="+(rev+1),null,true);
        assertEquals(200,pub.statusCode(),pub.body());
        assertTrue(a.call("GET","/api/notices",null,false).body().contains("2026年11月の時間割が公開されました"));
        assertEquals(before+1,node(a.call("GET",mine,null,false)).size());
        assertEquals(409,admin.call("POST",url+"/publish?revision="+(rev+1),null,true).statusCode());
        var second=new java.util.HashMap<String,Object>(slot);
        second.put("date",date.endsWith("30")?"2026-11-29":"2026-11-30");
        var collision=Map.of("revision",rev+2,"slots",java.util.List.of(second,slot));
        assertEquals(200,admin.call("PUT",url,collision,true).statusCode());
        assertEquals(409,admin.call("POST",url+"/publish?revision="+(rev+3),null,true).statusCode());
        assertEquals(before+1,node(a.call("GET",mine,null,false)).size());
        assertEquals(2,node(admin.call("GET",url,null,false)).path("draft").path("slots").size());
    }
    @Test void jointClassPublishesOneLessonForBothBoards() throws Exception {
        Client admin=new Client().login("admin-demo");
        var course=jdbc.queryForMap("SELECT course_id,teacher_id,class_id FROM courses WHERE course_code='DEV-C1'");
        long clazz=jdbc.queryForObject("INSERT INTO classes(academic_year,class_name,grade,is_active) VALUES (2026,?,3,true) RETURNING class_id",Long.class,"合同"+lesson);
        String student="J"+lesson;
        var added=admin.call("POST","/api/admin/students",Map.of("studentNo",student,"displayName","合同受講生","loginId",student,
            "studentState","ENROLLED","isActive",true),true);
        assertEquals(201,added.statusCode());
        String sid=node(added).path("id").asText();
        assertEquals(201,admin.call("POST","/api/admin/class-memberships",Map.of("classId",String.valueOf(clazz),
            "studentId",sid,"attendanceNo",1,"validFrom","2026-08-01"),true).statusCode());
        assertEquals(201,admin.call("POST","/api/admin/course-students",Map.of("courseId",course.get("course_id").toString(),
            "studentId",sid,"validFrom","2026-08-03","validUntil","2026-08-04","assignmentSource","CLASS","reason","合同授業"),true).statusCode());
        String path="/api/admin/monthly/"+clazz+"/2026-08";
        var slot=new java.util.HashMap<String,Object>(Map.of("date","2026-08-04","period",1,
            "courseId",course.get("course_id").toString(),"teacherId",course.get("teacher_id").toString(),"online",true));
        assertEquals(400,admin.call("PUT",path,Map.of("revision",0,"slots",java.util.List.of(slot)),true).statusCode());
        slot.put("date","2026-08-03");
        assertEquals(200,admin.call("PUT",path,Map.of("revision",0,"slots",java.util.List.of(slot)),true).statusCode());
        var published=admin.call("POST",path+"/publish?revision=1",null,true);
        assertEquals(200,published.statusCode(),published.body());
        String joint=node(admin.call("GET",path,null,false)).path("lessons").get(0).path("lessonId").asText();
        var primary=node(admin.call("GET","/api/admin/monthly/"+course.get("class_id")+"/2026-08",null,false)).path("lessons");
        assertTrue(primary.valueStream().anyMatch(l->joint.equals(l.path("lessonId").asText())));
        assertEquals(200,admin.call("GET",path+"/excel",null,false).statusCode());
    }

    @Test void classroomAislesAreNotAssignableAndAreExcludedFromCapacity() throws Exception {
        Client admin=new Client().login("admin-demo");
        long classroom=jdbc.queryForObject("INSERT INTO classrooms(classroom_name,current_layout_version,is_active) VALUES (?,1,true) RETURNING classroom_id",Long.class,"通路テスト"+lesson);
        String url="/api/admin/classrooms/"+classroom+"/layouts";
        var response=admin.call("POST",url,Map.of("rows",2,"columns",3,"aisles",java.util.List.of("1-2","2-2","2-3")),true);
        assertEquals(201,response.statusCode(),response.body());
        assertEquals(3,node(response).path("seatCount").asInt());
        assertEquals(3,node(admin.call("GET",url,null,false)).path("items").get(0).path("seatCount").asInt());
        assertEquals(400,admin.call("POST",url,Map.of("rows",2,"columns",3,"aisles",java.util.List.of("3-1")),true).statusCode());
        assertEquals(1,node(admin.call("GET",url,null,false)).path("items").size());
    }

    @Test void administratorsCanReadRostersButCannotRunReception() throws Exception {
        Client admin=new Client().login("admin-demo");
        assertEquals(200,admin.call("GET",path("roster"),null,false).statusCode());
        for(String action:java.util.List.of("open","close","qr/current","finalize","record-past"))
            assertEquals(403,admin.call("POST",path(action),rule(),true).statusCode(),action);
    }

    @Test void lessonEditsAndCsvRespectTimeConflicts() throws Exception {
        Client admin = new Client().login("admin-demo");
        String path = "/api/admin/lessons";
        String date = jdbc.queryForObject("""
            SELECT d::date::text FROM generate_series(date '2026-12-01',date '2026-12-31','1 day') d
            WHERE NOT EXISTS (SELECT FROM lessons WHERE lesson_date=d::date) ORDER BY d LIMIT 1
            """,String.class);
        String course = jdbc.queryForObject("SELECT course_id FROM courses WHERE course_code='DEV-C1'",String.class);
        String teacher = jdbc.queryForObject("SELECT teacher_id FROM teachers WHERE teacher_code='DEV-T1'",String.class);
        var first = Map.of("courseId",course,"teacherId",teacher,"periodNo","1","lessonDate",date,
            "startsAt",date+"T09:15:00+09:00","endsAt",date+"T10:45:00+09:00","deliveryMode","ONLINE",
            "executionStatus","PLANNED","planTreatment","COUNT","isMakeup",false);
        var created = admin.call("POST",path,first,true);
        assertEquals(201,created.statusCode(),created.body());
        String url = path+"/"+node(created).path("id").asText();
        long room = jdbc.queryForObject("INSERT INTO classrooms(classroom_name,current_layout_version,is_active) VALUES (?,1,true) RETURNING classroom_id",Long.class,"時間割テスト"+lesson);
        jdbc.update("INSERT INTO seats(classroom_id,layout_version,seat_code,row_position,column_position,is_active) VALUES (?,1,'A1',1,1,true)",room);
        var edit = admin.call("PATCH",url,Map.of("etag",node(created).path("etag").asText(),"deliveryMode","NORMAL",
            "classroomId",Long.toString(room),"seatLayoutVersion",1),true);
        assertEquals(200,edit.statusCode(),edit.body());
        var sameRoom = new java.util.HashMap<String,Object>(first);
        sameRoom.put("courseId",jdbc.queryForObject("SELECT course_id FROM courses WHERE course_code='DEV-C2'",String.class));
        sameRoom.put("teacherId",jdbc.queryForObject("SELECT teacher_id FROM teachers WHERE teacher_code='DEV-T2'",String.class));
        sameRoom.put("deliveryMode","NORMAL");
        sameRoom.put("classroomId",Long.toString(room));
        sameRoom.put("seatLayoutVersion",1);
        var roomConflict = admin.call("POST",path,sameRoom,true);
        assertEquals(409,roomConflict.statusCode(),roomConflict.body());
        assertTrue(roomConflict.body().contains("教室が使用中"),roomConflict.body());

        var adjacent = java.util.List.of("DEV-C2","DEV-T1",date,"1","10:45","12:15","ONLINE");
        var overlap = java.util.List.of("DEV-C2","DEV-T1",date,"1","09:30","10:00","NORMAL");
        var batch = admin.call("POST",path+"/import",java.util.List.of(adjacent,overlap),true);
        assertEquals(409,batch.statusCode(),batch.body());
        assertTrue(batch.body().contains("2件目") && batch.body().contains("担当教員"),batch.body());
        var single = admin.call("POST",path+"/import",java.util.List.of(adjacent),true);
        assertEquals(200,single.statusCode(),single.body());

        var studentConflict = java.util.List.of("DEV-C1","DEV-T2",date,"1","09:30","10:00","ONLINE");
        var rejected = admin.call("POST",path+"/import",java.util.List.of(studentConflict),true);
        assertEquals(409,rejected.statusCode(),rejected.body());
        assertTrue(rejected.body().contains("履修者"),rejected.body());
        var cancelled = admin.call("PATCH",url,Map.of("etag",node(edit).path("etag").asText(),
            "executionStatus","CANCELLED","planTreatment","REMOVE","cancellationScope","LESSON","cancellationNote","休講"),true);
        assertEquals(200,cancelled.statusCode(),cancelled.body());
        assertEquals(200,admin.call("POST",path+"/import",java.util.List.of(overlap),true).statusCode());
    }

    @Test void simultaneousLessonImportsCannotDoubleBookATeacher() throws Exception {
        Client firstAdmin = new Client().login("admin-demo");
        Client secondAdmin = new Client().login("admin-demo");
        String date = jdbc.queryForObject("""
            SELECT d::date::text FROM generate_series(date '2026-09-01',date '2026-09-30','1 day') d
            WHERE NOT EXISTS (SELECT FROM lessons WHERE lesson_date=d::date) ORDER BY d LIMIT 1
            """,String.class);
        var first = java.util.List.of("DEV-C1","DEV-T1",date,"1","09:15","10:45","NORMAL");
        var second = java.util.List.of("DEV-C2","DEV-T1",date,"1","10:00","11:00","NORMAL");
        String path = "/api/admin/lessons/import";
        var inFlight = CompletableFuture.supplyAsync(() -> {
            try {
                return firstAdmin.call("POST",path,java.util.List.of(first),true).statusCode();
            } catch (Exception e) {
                throw new java.util.concurrent.CompletionException(e);
            }
        });
        var other = secondAdmin.call("POST",path,java.util.List.of(second),true);
        assertEquals(java.util.List.of(200,409),java.util.stream.Stream.of(inFlight.join(),other.statusCode()).sorted().toList());
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM lessons WHERE lesson_date=?::date",Integer.class,date));
    }

    @Test void completeFlowKeepsPendingUntilFinalized() throws Exception {
        String token=open().path("qrPayload").asText();
        assertNotEquals(token,jdbc.queryForObject("SELECT token_hash FROM attendance_sessions WHERE lesson_id=?",String.class,lesson));
        var first=register(a,token); assertEquals(201,first.statusCode(),first.body());
        var original=node(first).path("registeredAt").asText();
        assertEquals(409,register(a,token).statusCode());
        assertEquals(original,roster().path("items").get(0).path("registeredAt").asText());
        assertEquals(200,teacher.call("POST",path("close"),null,true).statusCode());
        assertEquals("PENDING",roster().path("items").get(1).path("statusCode").asText());
        assertEquals(409,register(b,token).statusCode());
        assertEquals(409,teacher.call("POST",path("finalize"),null,true).statusCode());
        verification.checkPending();
        assertEquals(200,teacher.call("POST",path("finalize"),revision(),true).statusCode());
        var result=roster(); assertEquals("FINALIZED",result.path("lesson").path("attendanceState").asText());
        assertEquals("ABSENT",result.path("items").get(1).path("statusCode").asText());
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM attendance_histories h JOIN attendances a ON a.attendance_id=h.attendance_id WHERE a.lesson_id=?",Integer.class,lesson));
    }
    @Autowired com.attenda.backend.attendance.AttendanceJobs jobs;

    @Test void receptionHonorsTokyoDayAndClosesWithoutMarkingAbsences() throws Exception {
        clock.advance(-86400);
        assertEquals("LESSON_NOT_TODAY", node(teacher.call("POST",path("open"),rule(),true)).path("code").asText());
        clock.value.set(BASE);
        open();
        clock.advance(86400);
        jobs.closeExpiredLessons();
        assertEquals("CLOSED",roster().path("lesson").path("attendanceState").asText());
        assertEquals("PENDING",roster().path("items").get(0).path("statusCode").asText());
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM attendance_sessions WHERE lesson_id=? AND closed_at IS NULL",Integer.class,lesson));
    }

    @Test void repeatedLoginAttemptsAreLimitedForOneMinute() throws Exception {
        Client guest = new Client();
        String form = "loginId=throttle-fixture&password=wrong";
        for (int i = 0; i < 5; i++)
            assertEquals(401, guest.call("POST", "/api/auth/login", form, true).statusCode());
        var limited = guest.call("POST", "/api/auth/login", form, true);
        assertEquals(429, limited.statusCode());
        assertEquals("60", limited.headers().firstValue("Retry-After").orElseThrow());
        guest.login("student-b");
        clock.advance(60);
        assertEquals(401, guest.call("POST", "/api/auth/login", form, true).statusCode());
    }

    @Test void importsAreAtomicAndResetRevokesOldSessions() throws Exception {
        Client admin = new Client().login("admin-demo");
        String login = "csv" + lesson, teacherInitial = "CsvInitialPassword2026";
        String endpoint = "/api/admin/students/import";
        var first = java.util.List.of(login, "一括 太郎", login, "ENROLLED");
        var second = java.util.List.of(login+"b", "一括 花子", login, "ENROLLED");
        assertEquals(403,a.call("POST",endpoint,java.util.List.of(first),true).statusCode());
        assertEquals(409,admin.call("POST",endpoint,java.util.List.of(first,second),true).statusCode());
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM users WHERE login_id=?",Integer.class,login));
        var imported = admin.call("POST",endpoint,java.util.List.of(first),true);
        assertEquals(200,imported.statusCode(),imported.body());
        // 学生の初期パスワードは自動生成（英字と数字の12文字）で、登録結果に1回だけ含まれる
        String initial = node(imported).path("accounts").get(0).path("initialPassword").asText();
        assertTrue(initial.matches("[A-HJ-NP-Za-km-z2-9]{12}"), initial);
        assertFalse(admin.call("GET","/api/admin/students?q="+login,null,false).body().contains(initial));
        var teacherRow = java.util.List.of(login, "一括 教員",login+"t",teacherInitial);
        assertEquals(200,admin.call("POST","/api/admin/teachers/import",java.util.List.of(teacherRow),true).statusCode());
        var lessonRow = java.util.List.of("DEV-C1",login,"2026-10-21","1","09:15","10:45","NORMAL");
        var schedule = admin.call("POST","/api/admin/lessons/import",java.util.List.of(lessonRow),true);
        assertEquals(200,schedule.statusCode(),schedule.body());
        jdbc.update("DELETE FROM lessons WHERE teacher_id=(SELECT teacher_id FROM teachers WHERE teacher_code=?)",login);
        Client student = new Client();
        String form = "loginId="+login+"&password=";
        String authPath = "/api/auth/login", change = "/api/auth/password";
        assertEquals(200,student.call("POST",authPath,form+initial,true).statusCode());
        assertTrue(node(student.call("GET","/api/auth/me",null,false)).path("passwordChangeRequired").asBoolean());
        assertEquals(403,student.call("GET","/api/student/lessons",null,false).statusCode());
        String next = "UpdatedPersonal2026";
        assertEquals(400,student.call("POST",change,Map.of("currentPassword","wrong","newPassword",next),true).statusCode());
        assertEquals(200,student.call("POST",change,Map.of("currentPassword",initial,"newPassword",next),true).statusCode());
        assertEquals(401,student.call("POST",authPath,form+initial,true).statusCode());
        assertEquals(200,student.call("POST",authPath,form+next,true).statusCode());
        long uid = jdbc.queryForObject("SELECT user_id FROM users WHERE login_id=?",Long.class,login);
        String reset = "/api/admin/users/"+uid+"/reset-password";
        assertEquals(403,student.call("POST",reset,Map.of("loginId",login,"currentPassword",next),true).statusCode());
        assertEquals(400,admin.call("POST",reset,Map.of("loginId",login,"currentPassword","wrong"),true).statusCode());
        var result = admin.call("POST",reset,Map.of("loginId",login,"currentPassword","Automated-fixture-only-123!"),true);
        assertEquals(200,result.statusCode());
        assertEquals(401,student.call("GET","/api/auth/me",null,false).statusCode());
        String temporary = node(result).path("temporaryPassword").asText();
        assertEquals(200,student.call("POST",authPath,form+temporary,true).statusCode());
        assertEquals(403,student.call("GET","/api/student/lessons",null,false).statusCode());
        jdbc.update("UPDATE users SET temporary_password_until=CURRENT_TIMESTAMP-interval '1 minute' WHERE user_id=?",uid);
        assertEquals(401,student.call("GET","/api/auth/me",null,false).statusCode());
        assertEquals(401,student.call("POST",authPath,form+temporary,true).statusCode());
        assertEquals(2,jdbc.queryForObject("SELECT count(*) FROM password_events WHERE target_id=?",Integer.class,uid));
    }

    @Test void missedReceptionAndConcurrentFinalization() throws Exception {
        String past=path("record-past");
        var reason=Map.of("reason","紙の出席簿を確認");
        assertEquals(409,teacher.call("POST",past,reason,true).statusCode());
        clock.advance(3601);
        assertEquals(403,new Client().login("teacher-other").call("POST",past,reason,true).statusCode());
        String unresolved = "/api/teacher/lessons/unfinished";
        String tag = "\"lessonId\":\""+lesson+"\"";
        assertTrue(teacher.call("GET",unresolved,null,false).body().contains(tag));
        assertFalse(new Client().login("teacher-other").call("GET",unresolved,null,false).body().contains(tag));
        var result=node(teacher.call("POST",past,reason,true));
        assertEquals("CLOSED",result.path("lesson").path("attendanceState").asText());
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM attendance_sessions WHERE lesson_id=?",Integer.class,lesson));
        var old=revision();
        var row=result.path("items").get(0);
        var change=Map.of("statusCode","PRESENT","isLate",false,"isEarlyLeave",false,"version",0,"reason","紙で確認");
        assertEquals(200,teacher.call("PATCH","/api/teacher/attendances/"+row.path("attendanceId").asText(),change,true).statusCode());
        assertEquals("STALE_ROSTER",node(teacher.call("POST",path("finalize"),old,true)).path("code").asText());
        assertEquals(200,teacher.call("POST",path("finalize"),revision(),true).statusCode());
        assertFalse(teacher.call("GET",unresolved,null,false).body().contains(tag));
        String history="/api/teacher/attendances/";
        assertEquals(403,a.call("GET",history+"lessons",null,false).statusCode());
        assertEquals(403,a.call("GET",history+"students",null,false).statusCode());
        String filter="?courseId="+roster().path("lesson").path("courseId").asText();
        var grouped=node(teacher.call("GET",history+"lessons"+filter,null,false));
        assertTrue(grouped.path("total").asInt()>0);
        assertFalse(grouped.toString().contains("studentId"));
        assertTrue(node(teacher.call("GET",history+"students",null,false)).path("items").size()>0);
        assertEquals(400,teacher.call("GET",history+"lessons?page=0",null,false).statusCode());
        String register="/api/teacher/attendances/register?";
        String single=register+"lessonId="+lesson;
        String matrix=register+"courseId="+roster().path("lesson").path("courseId").asText();
        assertEquals(403,a.call("GET",single,null,false).statusCode());
        assertEquals(404,new Client().login("teacher-other").call("GET",single,null,false).statusCode());
        assertEquals(400,teacher.call("GET",matrix+"&lessonId="+lesson,null,false).statusCode());
        assertTrue(teacher.call("GET",single,null,false).body().startsWith("PK"));
        assertTrue(teacher.call("GET",matrix,null,false).body().startsWith("PK"));
        String export="/api/teacher/attendances/export?format=";
        assertEquals(403,a.call("GET",export+"csv",null,false).statusCode());
        assertTrue(teacher.call("GET",export+"csv",null,false).body().contains("学籍番号"));
        assertTrue(teacher.call("GET",export+"xlsx",null,false).body().startsWith("PK"));
    }
    @Test void studentRequestIsPrivateAndCanOnlyBeDecidedOnce() throws Exception {
        open();
        var row=roster().path("items").get(0);
        String target="/api/student/attendances/"+row.path("attendanceId").asText()+"/requests";
        var body=Map.of("reason","紙で提出しました","version",1);
        assertEquals(409,a.call("POST",target,body,true).statusCode());
        teacher.call("POST",path("close"),null,true);
        teacher.call("POST",path("finalize"),revision(),true);
        assertEquals(404,b.call("POST",target,body,true).statusCode());
        assertEquals(200,a.call("POST",target,body,true).statusCode());
        assertEquals(409,a.call("POST",target,body,true).statusCode());
        String requests="/api/teacher/correction-requests";
        var queued=node(teacher.call("GET",requests+"?lessonId="+lesson,null,false)).path("items").get(0);
        String url=requests+"/"+queued.path("requestId").asText()+"/resolve";
        var accept=Map.of("decision","APPROVED","response","紙で出席を確認","version",1,
            "statusCode","PRESENT","isLate",false,"isEarlyLeave",false);
        assertEquals(403,new Client().login("teacher-other").call("POST",url,accept,true).statusCode());
        assertEquals(200,teacher.call("POST",url,accept,true).statusCode());
        assertEquals(409,teacher.call("POST",url,accept,true).statusCode());
        assertEquals("PRESENT",roster().path("items").get(0).path("statusCode").asText());
        assertEquals(200,a.call("POST",target,Map.of("version",2,"reason","再確認"),true).statusCode());
        String id=node(teacher.call("GET",requests+"?lessonId="+lesson,null,false)).path("items").get(0).path("requestId").asText();
        assertEquals(200,teacher.call("POST",requests+"/"+id+"/resolve",Map.of("decision","RETURNED","response","詳細が必要です","version",2),true).statusCode());
        assertEquals(2,roster().path("items").get(0).path("version").asInt());
        assertEquals(200,a.call("GET","/api/student/attendances",null,false).statusCode());
        // 特別欠席は廃止：学生は申請できず、教員も新しく特別欠席にはできない
        assertEquals(400,a.call("POST",target,Map.of("version",2,"requestKind","SPECIAL_ABSENCE","reason","特別欠席の申請"),true).statusCode());
        assertEquals(200,a.call("POST",target,Map.of("version",2,"requestKind","APPROVED_ABSENCE","reason","公認欠席の申請"),true).statusCode());
        var absence=node(teacher.call("GET",requests+"?lessonId="+lesson,null,false)).path("items").get(0);
        assertEquals("APPROVED_ABSENCE",absence.path("requestKind").asText());
        var approveUrl=requests+"/"+absence.path("requestId").asText()+"/resolve";
        var resolution=new java.util.HashMap<String,Object>(accept);
        resolution.put("version",2);
        assertEquals(400,teacher.call("POST",approveUrl,resolution,true).statusCode());
        resolution.put("statusCode","SPECIAL_ABSENCE");
        assertEquals(400,teacher.call("POST",approveUrl,resolution,true).statusCode());
        resolution.put("statusCode","APPROVED_ABSENCE");
        assertEquals(200,teacher.call("POST",approveUrl,resolution,true).statusCode());
        assertEquals("APPROVED_ABSENCE",roster().path("items").get(0).path("statusCode").asText());
    }

    @Test void authorizationCsrfAndEligibilityAreEnforced() throws Exception {
        Client guest=new Client(); assertEquals(401,guest.call("GET","/api/auth/me",null,false).statusCode());
        assertEquals(403,guest.call("POST","/api/auth/login","loginId=teacher-demo&password=wrong",false).statusCode());
        assertEquals(401,guest.call("POST","/api/auth/login","loginId=teacher-demo&password=wrong",true).statusCode());
        assertEquals(401,guest.call("POST","/api/auth/login","loginId=teacher-demo&password="+"x".repeat(200),true).statusCode());
        assertEquals(403,a.call("GET",path("roster"),null,false).statusCode());
        assertEquals(403,new Client().login("teacher-other").call("GET",path("roster"),null,false).statusCode());
        String token=open().path("qrPayload").asText();
        assertEquals(403,register(new Client().login("student-c"),token).statusCode());
        assertEquals(403,a.call("POST","/api/student/attendances",Map.of("qrToken",token),false).statusCode());
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM attendances WHERE lesson_id=? AND registered_at IS NOT NULL",Integer.class,lesson));
    }
    @Test void oldQrAndExactExpiryAreRejected() throws Exception {
        String old=open().path("qrPayload").asText();
        var reissue=teacher.call("POST",path("open"),Map.of("expiresInSeconds",60),true);
        assertEquals(200,reissue.statusCode());
        String token=node(reissue).path("qrPayload").asText(); assertNotEquals(old,token);
        assertEquals(410,register(a,old).statusCode());
        clock.advance(60); assertEquals(410,register(a,token).statusCode());
    }
    @Test void automaticQrSharesOneTokenAndAcceptsPreviousUntilExactDeadline() throws Exception {
        var input = new java.util.HashMap<>(rule());
        input.put("expiresInSeconds",20);
        String previous = node(teacher.call("POST",path("open"),input,true)).path("qrPayload").asText();
        clock.advance(14);
        assertEquals(previous,node(teacher.call("POST",path("qr/current"),null,true)).path("qrPayload").asText());
        clock.advance(1);
        String current = node(teacher.call("POST",path("qr/current"),null,true)).path("qrPayload").asText();
        assertNotEquals(previous,current);
        assertEquals(current,node(new Client().login("teacher-demo").call("POST",path("qr/current"),null,true)).path("qrPayload").asText());
        clock.advance(4);
        assertEquals(201,register(a,previous).statusCode());
        clock.advance(1);
        assertEquals(410,register(b,previous).statusCode());
        assertEquals("QR_EXPIRED",jdbc.queryForObject("""
            SELECT result_code FROM attendance_verification_logs
            WHERE lesson_id=? AND attendance_id IS NULL
            """,String.class,lesson));
        teacher.call("POST",path("close"),null,true);
        assertEquals(409,register(b,current).statusCode());
        assertEquals(409,teacher.call("POST",path("qr/current"),null,true).statusCode());
    }
    @Test void guardPicksUpUntestedEntriesAndPreservesAttendanceWhenReviewed() throws Exception {
        String token = open().path("qrPayload").asText();
        assertEquals(201,register(a,token).statusCode());
        assertEquals("NOT_CHECKED",roster().path("items").get(0).path("verification").path("state").asText());
        verification.checkPending();
        assertEquals("CLEAR",roster().path("items").get(0).path("verification").path("state").asText());
        assertEquals(204,a.call("POST","/api/auth/logout",null,true).statusCode());
        a.login("student-b");
        assertEquals(201,register(a,token).statusCode());
        verification.checkPending();
        var items = roster().path("items");
        assertEquals("REVIEW_REQUIRED",items.get(0).path("verification").path("state").asText());
        assertEquals("REVIEW_REQUIRED",items.get(1).path("verification").path("state").asText());
        String path = "/api/teacher/attendances/"+items.get(0).path("attendanceId").asText()+"/verify";
        assertEquals(403,a.call("POST", path, Map.of("reason","本人確認"),true).statusCode());
        assertEquals(403,new Client().login("teacher-other").call("POST",path,Map.of("reason","本人確認"),true).statusCode());
        assertEquals(200,teacher.call("POST",path,Map.of("reason","座席で本人に確認"),true).statusCode());
        verification.checkPending();
        var reviewed = roster().path("items").get(0);
        assertEquals(items.get(0).path("statusCode"),reviewed.path("statusCode"));
        assertEquals(items.get(0).path("registeredAt"),reviewed.path("registeredAt"));
        assertEquals("VERIFIED",reviewed.path("verification").path("state").asText());
        assertEquals("座席で本人に確認",reviewed.path("verification").path("reviewReason").asText());
        assertEquals(409,teacher.call("POST",path,Map.of("reason","繰り返し"),true).statusCode());
    }
    @Test void simultaneousRegistrationStoresOneRow() throws Exception {
        String token=open().path("qrPayload").asText();
        var one=CompletableFuture.supplyAsync(()->{try{return register(a,token).statusCode();}catch(Exception e){throw new RuntimeException(e);}});
        var two=CompletableFuture.supplyAsync(()->{try{return register(a,token).statusCode();}catch(Exception e){throw new RuntimeException(e);}});
        assertEquals(java.util.Set.of(201,409),java.util.Set.of(one.join(),two.join()));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM attendances WHERE lesson_id=? AND registered_at IS NOT NULL",Integer.class,lesson));
    }
    @Test void criteriaAndTransitionsAreLocked() throws Exception {
        assertEquals(409,teacher.call("POST",path("finalize"),null,true).statusCode());
        assertEquals(409,teacher.call("POST",path("close"),null,true).statusCode());
        open(); assertEquals(409,teacher.call("POST",path("open"),rule(),true).statusCode());
        assertEquals(409,teacher.call("POST",path("finalize"),null,true).statusCode());
    }
    @Test void exactLateBoundaryUsesServerTime() throws Exception {
        String token=open().path("qrPayload").asText(); clock.advance(20);
        var r=register(a,token); assertEquals(201,r.statusCode()); assertTrue(node(r).path("isLate").asBoolean());
    }
    @Test void correctionsAreAuditedAndInitialTimeIsImmutable() throws Exception {
        String token=open().path("qrPayload").asText(); assertEquals(201,register(a,token).statusCode());
        JsonNode student=roster().path("items").get(0); String aid=student.path("attendanceId").asText();
        String original=student.path("registeredAt").asText();
        Map<String,Object> correction=Map.of("statusCode","PRESENT","isLate",false,"isEarlyLeave",true,"reason","教員が本人に確認","leftAt",BASE.toString(),"remarks","本人の退出を確認","version",student.path("version").asInt());
        assertEquals(200,teacher.call("PATCH","/api/teacher/attendances/"+aid,correction,true).statusCode());
        assertEquals(409,teacher.call("PATCH","/api/teacher/attendances/"+aid,correction,true).statusCode());
        var forged=new java.util.HashMap<>(correction);forged.put("version",student.path("version").asInt()+1);forged.put("registeredAt",BASE.minusSeconds(500).toString());
        assertEquals(400,teacher.call("PATCH","/api/teacher/attendances/"+aid,forged,true).statusCode());
        assertEquals(original,roster().path("items").get(0).path("registeredAt").asText());
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM attendance_histories WHERE attendance_id=?",Integer.class,Long.parseLong(aid)));
        var invalid=new java.util.HashMap<>(correction);invalid.put("reason","");
        assertEquals(400,teacher.call("PATCH","/api/teacher/attendances/"+aid,invalid,true).statusCode());
    }
    @Test void disabledAccountCannotUseExistingSession() throws Exception {
        try {
            jdbc.update("UPDATE users SET is_active=false WHERE login_id='student-a'");
            assertEquals(401,a.call("GET","/api/student/lessons?date=2026-10-20",null,false).statusCode());
        } finally { jdbc.update("UPDATE users SET is_active=true WHERE login_id='student-a'"); }
    }

    @Test void correctionContractValidatesEarlyLeaveAndNullImmutableField() throws Exception {
        open();var item=roster().path("items").get(1);String aid=item.path("attendanceId").asText();
        var request=new java.util.HashMap<String,Object>();request.put("statusCode","PRESENT");request.put("isLate",true);request.put("isEarlyLeave",true);request.put("reason","本人確認");request.put("version",0);
        assertEquals(400,teacher.call("PATCH","/api/teacher/attendances/"+aid,request,true).statusCode());
        clock.advance(120);request.put("leftAt",BASE.plusSeconds(30).toString());request.put("remarks","事後に到着と退出を確認");
        assertEquals(200,teacher.call("PATCH","/api/teacher/attendances/"+aid,request,true).statusCode());
        var row=roster().path("items").get(1);assertEquals(BASE.plusSeconds(120),Instant.parse(row.path("registeredAt").asText()));assertEquals("事後に到着と退出を確認",row.path("remarks").asText());
        request.put("version",1);request.put("remarks","再確認した備考");assertEquals(200,teacher.call("PATCH","/api/teacher/attendances/"+aid,request,true).statusCode());
        assertEquals(2,jdbc.queryForObject("SELECT count(*) FROM attendance_histories WHERE attendance_id=?",Integer.class,Long.parseLong(aid)));
        request.put("version",2);request.put("registeredAt",null);var rejected=teacher.call("PATCH","/api/teacher/attendances/"+aid,request,true);assertEquals(400,rejected.statusCode());assertEquals("REGISTERED_AT_IMMUTABLE",node(rejected).path("code").asText());
    }
    @Test void earlyDepartureAtThirtyMinutesPreservesFactsAndChangesTheClassification() throws Exception {
        var token=open().path("qrPayload").asText();
        clock.advance(20);
        String registered=node(register(a,token)).path("registeredAt").asText();
        var aid=roster().path("items").get(0).path("attendanceId").asText();
        assertEquals(BASE.plusSeconds(1800),Instant.parse(roster().path("lesson").path("earlyLeaveBeforeAt").asText()));
        clock.advance(1800);
        var request=new java.util.HashMap<String,Object>(Map.of(
            "statusCode","PRESENT","isLate",true,"isEarlyLeave",true,"reason","退出時刻を確認","version",1,
            "leftAt",BASE.plusSeconds(1799).toString()));
        String endpoint="/api/teacher/attendances/"+aid;
        var beforeBoundary=teacher.call("PATCH",endpoint,request,true);
        assertEquals(200,beforeBoundary.statusCode(),beforeBoundary.body());
        var absent=node(beforeBoundary).path("items").get(0);
        assertEquals("ABSENT",absent.path("statusCode").asText());
        assertTrue(absent.path("isEarlyLeave").asBoolean());
        assertEquals(registered,absent.path("registeredAt").asText());
        assertEquals(BASE.plusSeconds(1799),Instant.parse(absent.path("leftAt").asText()));
        request.put("version",2);request.put("leftAt",BASE.plusSeconds(1800).toString());
        var atBoundary=teacher.call("PATCH",endpoint,request,true);
        assertEquals(200,atBoundary.statusCode(),atBoundary.body());
        var late=node(atBoundary).path("items").get(0);
        assertEquals("PRESENT",late.path("statusCode").asText());
        assertTrue(late.path("isLate").asBoolean());assertTrue(late.path("isEarlyLeave").asBoolean());
        assertEquals(registered,late.path("registeredAt").asText());
    }
    @Test void pendingCorrectionKeepsOriginalTimeAndCannotReopenFinalizedRecord() throws Exception {
        var token=open().path("qrPayload").asText();register(a,token);var row=roster().path("items").get(0);String aid=row.path("attendanceId").asText(),initial=row.path("registeredAt").asText();
        var r=Map.of("statusCode","PENDING","isLate",false,"isEarlyLeave",false,"reason","確認のため未確認へ戻す","version",1);
        assertEquals(200,teacher.call("PATCH","/api/teacher/attendances/"+aid,r,true).statusCode());assertEquals(initial,roster().path("items").get(0).path("registeredAt").asText());
        assertEquals("TEACHER_REVIEW", node(register(a, token)).path("code").asText());
        var lessons = node(a.call("GET", "/api/student/lessons?date=2026-10-20", null, false));
        boolean found = false;
        for (var item : lessons.path("items")) {
            if (item.path("lessonId").asText().equals(Long.toString(lesson))) {
                assertTrue(item.path("awaitingTeacher").asBoolean());
                found = true;
            }
        }
        assertTrue(found);
        teacher.call("POST",path("close"),null,true);
        verification.checkPending();
        assertEquals(200, teacher.call("POST",path("finalize"),revision(),true).statusCode());
        var r2=new java.util.HashMap<>(r);r2.put("version",3);assertEquals(409,teacher.call("PATCH","/api/teacher/attendances/"+aid,r2,true).statusCode());
    }
    @Test void ruleFieldsAreReturnedAndPresenceIncludingNullLocksReissue() throws Exception {
        open();var l=roster().path("lesson");assertEquals(BASE,Instant.parse(l.path("attendanceBaseAt").asText()));assertEquals("検証用の初期基準",l.path("attendanceRuleNote").asText());assertFalse(l.path("ruleSetByName").asText().isBlank());
        var r=new java.util.HashMap<String,Object>();r.put("expiresInSeconds",60);r.put("attendanceBaseAt",null);
        assertEquals(409,teacher.call("POST",path("open"),r,true).statusCode());
    }
    @Test void initialRulesRequireTtlAndSameDay() throws Exception {
        var r=new java.util.HashMap<>(rule());r.remove("expiresInSeconds");assertEquals(400,teacher.call("POST",path("open"),r,true).statusCode());
        r=new java.util.HashMap<>(rule());r.put("attendanceBaseAt",BASE.minusSeconds(86400).toString());assertEquals(400,teacher.call("POST",path("open"),r,true).statusCode());
        r=new java.util.HashMap<>(rule());r.put("earlyLeaveBeforeAt",BASE.minusSeconds(20).toString());assertEquals(400,teacher.call("POST",path("open"),r,true).statusCode());
    }
    @Test void reportsEnforceOwnershipAndAuditScope() throws Exception {
        open();var row=roster().path("items").get(0);String aid=row.path("attendanceId").asText();String course=roster().path("lesson").path("courseId").asText();
        teacher.call("PATCH","/api/teacher/attendances/"+aid,Map.of("statusCode","APPROVED_ABSENCE","isLate",false,"isEarlyLeave",false,"reason","申請を確認","version",0,"remarks","承認済み申請"),true);
        var mine=a.call("GET","/api/student/attendances?courseId="+course,null,false);assertEquals(200,mine.statusCode());assertFalse(mine.body().contains("検証用 学生B"));assertFalse(mine.body().contains("studentNo"));
        assertEquals(403,a.call("GET","/api/teacher/attendances/"+aid+"/history",null,false).statusCode());
        assertEquals(403,new Client().login("teacher-other").call("GET","/api/teacher/attendances/"+aid+"/history",null,false).statusCode());
        var audit=teacher.call("GET","/api/teacher/attendances/"+aid+"/history",null,false);assertEquals(200,audit.statusCode());assertTrue(audit.body().contains("承認済み申請"));assertEquals("PENDING",node(audit).path("items").get(0).path("beforeValues").path("status_code").asText());
        var summary=a.call("GET","/api/student/courses/"+course+"/summary",null,false);assertEquals(200,summary.statusCode());assertTrue(node(summary).path("remainingFullAbsences").isNull());assertEquals("NOT_FINALIZED",node(summary).path("eligibility").asText());
        assertEquals(403,new Client().login("student-c").call("GET","/api/student/courses/"+course+"/summary",null,false).statusCode());
    }
    @Test void adminCreatesAccountsWithoutReturningCredentialsAndRejectsPrivilegeEscalation() throws Exception {
        Client admin=new Client().login("admin-demo");String suffix=java.util.UUID.randomUUID().toString().substring(0,8);
        assertEquals(400,admin.call("POST","/api/admin/students",Map.of("studentNo","X"+suffix,"displayName","手入力不可","loginId","x-"+suffix,"password","Fixture-only-password-987!","studentState","ENROLLED","isActive",true),true).statusCode());
        var r=admin.call("POST","/api/admin/students",Map.of("studentNo","N"+suffix,"displayName","追加テスト学生","loginId","user-"+suffix,"studentState","ENROLLED","isActive",true),true);
        assertEquals(201,r.statusCode(),r.body());assertFalse(r.body().contains("passwordHash"));String id=node(r).path("id").asText();String etag=node(r).path("etag").asText();
        String generated=node(r).path("initialPassword").asText();assertTrue(generated.matches("[A-HJ-NP-Za-km-z2-9]{12}"),generated);
        assertFalse(admin.call("GET","/api/admin/students/"+id,null,false).body().contains(generated));
        assertEquals(200,new Client().call("POST","/api/auth/login","loginId=user-"+suffix+"&password="+generated,true).statusCode());
        assertEquals(200,admin.call("PATCH","/api/admin/students/"+id,Map.of("etag",etag,"isActive",false),true).statusCode());
        assertEquals(409,admin.call("PATCH","/api/admin/students/"+id,Map.of("etag",etag,"isActive",true),true).statusCode());
        assertEquals(403,a.call("GET","/api/admin/students",null,false).statusCode());assertEquals(403,teacher.call("POST","/api/admin/subjects",Map.of(),true).statusCode());
        assertFalse(admin.call("GET","/api/admin/students",null,false).body().contains("password"));
        // クラス別表示：どのクラスにも所属していない学生として出る。教員は絞り込めない
        assertTrue(admin.call("GET","/api/admin/students?classId=none&q=user-"+suffix,null,false).body().contains("user-"+suffix));
        assertEquals(400,admin.call("GET","/api/admin/teachers?classId=none",null,false).statusCode());
        assertEquals(400,admin.call("GET","/api/admin/class-memberships?classId=none",null,false).statusCode());
    }
    @Test void adminSubjectValidatesReferencesDuplicatesAndNumericBounds() throws Exception {
        Client admin=new Client().login("admin-demo");String suffix=java.util.UUID.randomUUID().toString().substring(0,8);String type=jdbc.queryForObject("SELECT subject_type_id::text FROM subject_types ORDER BY subject_type_id LIMIT 1",String.class);
        var req=Map.of("subjectCode","S"+suffix,"subjectName","科目追加検証","subjectTypeId",type,"isActive",true);
        var r=admin.call("POST","/api/admin/subjects",req,true);assertEquals(201,r.statusCode(),r.body());assertEquals(409,admin.call("POST","/api/admin/subjects",req,true).statusCode());
        var invalid=new java.util.HashMap<>(req);invalid.put("subjectCode","X"+suffix);invalid.put("subjectTypeId","999999999");assertEquals(400,admin.call("POST","/api/admin/subjects",invalid,true).statusCode());
        assertEquals(400,admin.call("POST","/api/admin/subject-types",Map.of("typeName","型"+suffix,"requiredNumerator",4,"requiredDenominator",3),true).statusCode());
        assertEquals(400,admin.call("GET","/api/admin/subjects?page=0",null,false).statusCode());assertEquals(404,admin.call("GET","/api/admin/users",null,false).statusCode());
    }
    @Test void layoutsKeepHistoryAndAssignmentsLockAtReceptionStart() throws Exception {
        Client admin=new Client().login("admin-demo");String suffix=java.util.UUID.randomUUID().toString().substring(0,8);
        var room=node(admin.call("POST","/api/admin/classrooms",Map.of("classroomName","教室"+suffix,"isActive",true),true));String classroom=room.path("id").asText();
        var layout=admin.call("POST","/api/admin/classrooms/"+classroom+"/layouts",Map.of("rows",1,"columns",2),true);assertEquals(201,layout.statusCode(),layout.body());
        var version = node(admin.call("GET", "/api/admin/classrooms/" + classroom + "/layouts", null, false))
            .path("items").get(0);
        assertEquals(1, version.path("rowCount").asInt());
        assertEquals(2, version.path("columnCount").asInt());
        assertEquals(2, version.path("seatCount").asInt());
        // Give the seating scenario its own day, separate from the shared attendance fixtures.
        var date = jdbc.queryForObject("""
            SELECT d::date FROM generate_series(date '2026-10-01',date '2026-10-31','1 day') d
            WHERE NOT EXISTS (SELECT FROM lessons WHERE lesson_date=d::date) ORDER BY d LIMIT 1
            """, java.time.LocalDate.class);
        var start = date.atTime(9,15).atOffset(ZoneOffset.ofHours(9));
        var l=node(admin.call("GET","/api/admin/lessons/"+lesson,null,false));
        var update=admin.call("PATCH","/api/admin/lessons/"+lesson,Map.of("etag",l.path("etag").asText(),
            "lessonDate",date.toString(),"startsAt",start.toString(),"endsAt",start.plusMinutes(90).toString(),
            "classroomId",classroom,"seatLayoutVersion",1),true);
        assertEquals(200,update.statusCode(),update.body());
        var view=node(admin.call("GET","/api/admin/lessons/"+lesson+"/seats",null,false));String seat=view.path("seats").get(0).path("seatId").asText();String student=view.path("unassigned").get(0).path("studentId").asText();
        assertEquals(200,admin.call("PUT","/api/admin/lessons/"+lesson+"/seat-assignments",Map.of("revision",view.path("revision").asText(),"items",java.util.List.of(Map.of("studentId",student,"seatId",seat))),true).statusCode());
        var stale = admin.call("PUT","/api/admin/lessons/"+lesson+"/seat-assignments",Map.of("revision",view.path("revision").asText(),"items",java.util.List.of()),true);
        assertEquals("STALE_SEATS",node(stale).path("code").asText());
        var latest=node(admin.call("GET","/api/admin/lessons/"+lesson+"/seats",null,false));
        var duplicate=Map.of("revision", latest.path("revision").asText(),"items",java.util.List.of(Map.of("studentId",student,"seatId",seat),Map.of("studentId",view.path("unassigned").get(1).path("studentId").asText(),"seatId",seat)));
        assertEquals(409,admin.call("PUT","/api/admin/lessons/"+lesson+"/seat-assignments",duplicate,true).statusCode());
        String spare=view.path("seats").get(1).path("seatId").asText();
        String saveUrl="/api/admin/lessons/"+lesson+"/seat-assignments";
        var assignment=java.util.List.of(Map.of("studentId",student,"seatId",seat));
        String rev=latest.path("revision").asText();
        assertEquals(400,admin.call("PUT",saveUrl,Map.of("revision",rev,"items",assignment,"excludedSeatIds",java.util.List.of(seat)),true).statusCode());
        var updateSeats=admin.call("PUT",saveUrl,Map.of("revision",rev,"items",assignment,"excludedSeatIds",java.util.List.of(spare)),true);
        assertEquals(200,updateSeats.statusCode(),updateSeats.body());
        var excluded=node(teacher.call("GET",path("seats"),null,false)).path("seats").get(1);
        assertTrue(excluded.path("excluded").asBoolean());
        assertFalse(excluded.path("isActive").asBoolean());
        assertEquals(200,admin.call("GET","/api/admin/seat-options?date=2026-10-20",null,false).statusCode());
        assertEquals(403,a.call("GET","/api/admin/seat-options?date=2026-10-20",null,false).statusCode());
        admin.call("POST","/api/admin/classrooms/"+classroom+"/layouts",Map.of("rows",2,"columns",2),true);
        assertEquals(2,node(teacher.call("GET",path("seats"),null,false)).path("seats").size());
        // 担当教員も開始前の座席割当を保存できる
        var teacherView=node(teacher.call("GET",path("seats"),null,false));
        var byTeacher=teacher.call("PUT",path("seat-assignments"),Map.of("revision",teacherView.path("revision").asText(),"items",assignment),true);
        assertEquals(200,byTeacher.statusCode(),byTeacher.body());
        assertEquals(403,a.call("PUT",path("seat-assignments"),Map.of("revision","x","items",java.util.List.of()),true).statusCode());
        clock.value.set(start.toInstant());
        var opened=teacher.call("POST",path("open"),Map.of("expiresInSeconds",60,"attendanceBaseAt",start.toString(),
            "lateAfterAt",start.plusMinutes(1).toString(),"reason","座席テスト"),true);
        assertEquals(200,opened.statusCode(),opened.body());
        assertEquals(409,admin.call("PUT","/api/admin/lessons/"+lesson+"/seat-assignments",Map.of("items",java.util.List.of()),true).statusCode());assertEquals(403,a.call("GET",path("seats"),null,false).statusCode());
        assertEquals(409,teacher.call("PUT",path("seat-assignments"),Map.of("revision",teacherView.path("revision").asText(),"items",assignment),true).statusCode());
        // 開始後は席だけを移せる。移動先に別の学生がいれば入れ替え、出席記録は変わらない
        String other=view.path("unassigned").get(1).path("studentId").asText();
        String beforeRoster=node(teacher.call("GET",path("roster"),null,false)).path("items").toString();
        var moved=teacher.call("POST",path("seat-moves"),Map.of("studentId",other,"seatId",seat,"reason","前の席へ"),true);
        assertEquals(200,moved.statusCode(),moved.body());
        var after=node(moved);
        assertEquals(other,after.path("seats").get(0).path("studentId").asText());
        assertEquals(2,after.path("moves").size());
        assertEquals(beforeRoster,node(teacher.call("GET",path("roster"),null,false)).path("items").toString());
        var back=teacher.call("POST",path("seat-moves"),Map.of("studentId",student,"seatId",spare),true);
        assertEquals(200,back.statusCode(),back.body());
        assertFalse(node(back).path("seats").get(1).path("excluded").asBoolean());
        assertEquals(400,teacher.call("POST",path("seat-moves"),Map.of("studentId",student,"seatId",spare),true).statusCode());
        assertEquals(403,a.call("POST",path("seat-moves"),Map.of("studentId",student,"seatId",seat),true).statusCode());
    }

    @Test void attendanceAlertsAreScopedByRole() throws Exception {
        Client admin=new Client().login("admin-demo");
        var all=admin.call("GET","/api/teacher/attendance-alerts",null,false);
        assertEquals(200,all.statusCode(),all.body());
        assertEquals(1,node(all).path("margin").asInt());
        assertEquals(200,teacher.call("GET","/api/teacher/attendance-alerts",null,false).statusCode());
        var own=a.call("GET","/api/student/attendance-alerts",null,false);
        assertEquals(200,own.statusCode(),own.body());
        for(var item:node(own).path("items"))assertEquals(node(a.call("GET","/api/auth/me",null,false)).path("studentId").asText(),item.path("studentId").asText());
        assertEquals(403,a.call("GET","/api/teacher/attendance-alerts",null,false).statusCode());
    }

    @Test void homeroomTeacherSeesOnlyOwnClassAndCannotChangeIt() throws Exception {
        long student=Long.parseLong(node(a.call("GET","/api/auth/me",null,false)).path("studentId").asText());
        long classId=jdbc.queryForObject("SELECT class_id FROM class_memberships WHERE student_id=? ORDER BY valid_from DESC LIMIT 1",Long.class,student);
        long teacherId=jdbc.queryForObject("SELECT t.teacher_id FROM teachers t JOIN users u ON u.user_id=t.user_id WHERE u.login_id='teacher-demo'",Long.class);
        long term=jdbc.queryForObject("SELECT term_id FROM academic_terms WHERE starts_on<=DATE '2026-10-20' AND ends_on>=DATE '2026-10-20' ORDER BY starts_on DESC LIMIT 1",Long.class);
        Long before=jdbc.queryForObject("SELECT homeroom_teacher_id FROM classes WHERE class_id=?",Long.class,classId);
        Client other=new Client().login("teacher-other");
        // 担任でない教員にはクラスが出ず、学生の詳細も見られない
        jdbc.update("UPDATE classes SET homeroom_teacher_id=NULL WHERE class_id=?",classId);
        try {
            assertEquals(0,node(teacher.call("GET","/api/teacher/homeroom",null,false)).path("classes").size());
            assertEquals(403,teacher.call("GET","/api/teacher/homeroom/classes/"+classId+"?termId="+term,null,false).statusCode());
            assertEquals(403,teacher.call("GET","/api/teacher/homeroom/students/"+student+"?termId="+term,null,false).statusCode());
            jdbc.update("UPDATE classes SET homeroom_teacher_id=? WHERE class_id=?",teacherId,classId);
            var overview=teacher.call("GET","/api/teacher/homeroom",null,false);assertEquals(200,overview.statusCode(),overview.body());
            boolean listed=false;for(JsonNode c:node(overview).path("classes"))listed|=c.path("classId").asText().equals(Long.toString(classId));assertTrue(listed);
            var summary=teacher.call("GET","/api/teacher/homeroom/classes/"+classId+"?termId="+term,null,false);assertEquals(200,summary.statusCode(),summary.body());
            boolean found=false;for(JsonNode s:node(summary).path("items"))if(s.path("studentId").asText().equals(Long.toString(student))){found=true;assertTrue(s.has("absenceDays"));assertTrue(s.has("attendanceDays"));}
            assertTrue(found);
            var detail=teacher.call("GET","/api/teacher/homeroom/students/"+student+"?termId="+term,null,false);assertEquals(200,detail.statusCode(),detail.body());
            assertTrue(node(detail).path("days").has("points"));assertTrue(node(detail).path("courses").isArray());assertTrue(node(detail).path("lessons").isArray());
            // 別の教員・学生は見られない。担任の画面に書き込みのAPIはない
            assertEquals(403,other.call("GET","/api/teacher/homeroom/classes/"+classId+"?termId="+term,null,false).statusCode());
            assertEquals(403,other.call("GET","/api/teacher/homeroom/students/"+student+"?termId="+term,null,false).statusCode());
            assertEquals(403,a.call("GET","/api/teacher/homeroom",null,false).statusCode());
            assertEquals(400,teacher.call("GET","/api/teacher/homeroom/classes/"+classId,null,false).statusCode());
            Client admin=new Client().login("admin-demo");
            assertEquals(200,admin.call("GET","/api/teacher/homeroom/students/"+student+"?termId="+term,null,false).statusCode());
        } finally {
            jdbc.update("UPDATE classes SET homeroom_teacher_id=? WHERE class_id=?",before,classId);
        }
    }

    @Test void periodTermAndZeroNumeratorHaveValidCreateAndUpdateContracts() throws Exception {
        Client admin=new Client().login("admin-demo");String suffix=java.util.UUID.randomUUID().toString().substring(0,7);
        var type=admin.call("POST","/api/admin/subject-types",Map.of("typeName","任意"+suffix,"requiredNumerator",0,"requiredDenominator",3),true);assertEquals(201,type.statusCode(),type.body());
        String id=node(type).path("id").asText(),etag=node(type).path("etag").asText();var changed=admin.call("PATCH","/api/admin/subject-types/"+id,Map.of("etag",etag,"requiredNumerator",2),true);assertEquals(200,changed.statusCode(),changed.body());
        assertEquals(400,admin.call("POST","/api/admin/academic-terms",Map.of("academicYear",2026,"termName",suffix,"startsOn","2026-12-31","endsOn","2026-01-01"),true).statusCode());
        int period=jdbc.queryForObject("SELECT COALESCE(max(period_no),0)+1 FROM periods",Integer.class);
        var created=admin.call("POST","/api/admin/periods",Map.of("periodNo",period,"startTime","10:00","endTime","10:50"),true);assertEquals(201,created.statusCode(),created.body());
        var updated=admin.call("PATCH","/api/admin/periods/"+period,Map.of("etag",node(created).path("etag").asText(),"endTime","11:00"),true);assertEquals(200,updated.statusCode(),updated.body());
        assertEquals(400,admin.call("PATCH","/api/admin/periods/"+period,Map.of("etag",node(updated).path("etag").asText(),"endTime","09:00"),true).statusCode());
    }
    @Test void courseTargetChangeIsRejectedAfterReceptionStart() throws Exception {
        open();Client admin=new Client().login("admin-demo");String course=roster().path("lesson").path("courseId").asText();String student=roster().path("items").get(0).path("studentId").asText();
        var rows=node(admin.call("GET","/api/admin/course-students?pageSize=200",null,false)).path("items");JsonNode target=null;for(JsonNode row:rows)if(row.path("courseId").asText().equals(course)&&row.path("studentId").asText().equals(student))target=row;assertNotNull(target);
        assertEquals(409,admin.call("PATCH","/api/admin/course-students/"+target.path("id").asText(),Map.of("etag",target.path("etag").asText(),"validUntil","2026-10-20","reason","期間変更の検証"),true).statusCode());
        var c=node(admin.call("GET","/api/admin/courses/"+course,null,false));assertEquals(409,admin.call("PATCH","/api/admin/courses/"+course,Map.of("etag",c.path("etag").asText(),"requiredNumerator",1),true).statusCode());
        var updatedCourse=admin.call("PATCH","/api/admin/courses/"+course,Map.of("etag",c.path("etag").asText(),"plannedTotalPeriods",c.path("plannedTotalPeriods").asInt()+1),true);assertEquals(200,updatedCourse.statusCode(),updatedCourse.body());
        var restoredCourse=admin.call("PATCH","/api/admin/courses/"+course,Map.of("etag",node(updatedCourse).path("etag").asText(),"plannedTotalPeriods",c.path("plannedTotalPeriods").asInt()),true);assertEquals(200,restoredCourse.statusCode());
        var memberships=node(admin.call("GET","/api/admin/class-memberships?pageSize=200",null,false)).path("items");
        for(JsonNode membership:memberships)if(membership.path("studentId").asText().equals(student)){assertEquals(409,admin.call("PATCH","/api/admin/class-memberships/"+membership.path("id").asText(),Map.of("etag",membership.path("etag").asText(),"attendanceNo",99),true).statusCode());break;}
        var l=node(admin.call("GET","/api/admin/lessons/"+lesson,null,false));assertEquals(409,admin.call("PATCH","/api/admin/lessons/"+lesson,Map.of("etag",l.path("etag").asText(),"deliveryMode","ONLINE"),true).statusCode());
    }
    @Test void overlappingMembershipsRejectAndRollbackEntireTransaction() throws Exception {
        Client admin=new Client().login("admin-demo");String suffix=java.util.UUID.randomUUID().toString().substring(0,8);
        var room=node(admin.call("POST","/api/admin/classes",Map.of("academicYear",2026,"className","所属"+suffix,"grade",1,"isActive",true),true));
        var student=node(admin.call("POST","/api/admin/students",Map.of("studentNo","M"+suffix,"displayName","所属検証","loginId","m-"+suffix,"studentState","ENROLLED","isActive",true),true));
        var row=Map.of("studentId",student.path("id").asText(),"classId",room.path("id").asText(),"attendanceNo",1,"validFrom","2026-01-01","validUntil","2026-06-01");
        assertEquals(201,admin.call("POST","/api/admin/class-memberships",row,true).statusCode());var adjacent=new java.util.HashMap<>(row);adjacent.put("validFrom","2026-06-01");adjacent.put("validUntil","2027-01-01");assertEquals(201,admin.call("POST","/api/admin/class-memberships",adjacent,true).statusCode());
        var overlap=new java.util.HashMap<>(row);overlap.put("validFrom","2026-05-31");overlap.put("validUntil","2026-12-31");assertEquals(409,admin.call("POST","/api/admin/class-memberships",overlap,true).statusCode());assertEquals(2,jdbc.queryForObject("SELECT count(*) FROM class_memberships WHERE student_id=?",Integer.class,Long.parseLong(student.path("id").asText())));
        assertEquals(2,node(admin.call("GET","/api/admin/class-memberships?q=M"+suffix,null,false)).path("total").asInt());
    }
    @Test void noticeScopeReadAndWithdrawal() throws Exception {
        String url="/api/notices";
        var admin=new Client().login("admin-demo");
        var other=new Client().login("teacher-other");
        assertEquals(403,a.call("GET",url+"/targets",null,false).statusCode());
        assertEquals(403,teacher.call("POST",url+"/preview",Map.of("kind","ALL","key","all"),true).statusCode());
        var msg=new java.util.HashMap<String,Object>();
        String sid=jdbc.queryForObject("SELECT student_id::text FROM students JOIN users USING(user_id) WHERE login_id='student-a'",String.class);
        msg.put("kind","STUDENT");msg.put("key",sid);
        assertEquals(403,other.call("POST",url+"/preview",msg,true).statusCode());
        var preview=teacher.call("POST",url+"/preview",msg,true);
        assertEquals(200,preview.statusCode(),preview.body());
        msg.put("title","連絡テスト");msg.put("body","確認してください");msg.put("priority","IMPORTANT");
        msg.put("clientKey",java.util.UUID.randomUUID().toString());
        msg.put("revision","old");
        assertEquals(409,teacher.call("POST",url,msg,true).statusCode());
        msg.put("revision",node(preview).path("revision").asText());
        assertEquals(403,other.call("POST",url,msg,true).statusCode());
        var sent=teacher.call("POST",url,msg,true);
        assertEquals(200,sent.statusCode(),sent.body());
        String id=node(sent).path("noticeId").asText();
        assertEquals(409,teacher.call("POST",url,msg,true).statusCode());
        assertTrue(a.call("GET",url,null,false).body().contains("連絡テスト"));
        assertFalse(b.call("GET",url,null,false).body().contains("連絡テスト"));
        assertEquals(404,b.call("POST",url+"/"+id+"/read",null,true).statusCode());
        assertEquals(200,a.call("POST",url+"/"+id+"/read",null,true).statusCode());
        assertEquals(1,node(teacher.call("GET",url+"/sent",null,false)).get(0).path("reads").asInt());
        assertEquals(404,admin.call("POST",url+"/"+id+"/withdraw",null,true).statusCode());
        assertEquals(200,teacher.call("POST",url+"/"+id+"/withdraw",null,true).statusCode());
        assertFalse(a.call("GET",url,null,false).body().contains("連絡テスト"));
    }

    @Test void scheduledStaffAnnouncement() throws Exception {
        var admin=new Client().login("admin-demo");
        String url="/api/notices";
        var target=Map.of("kind","TEACHERS","key","all");
        var preview=admin.call("POST",url+"/preview",target,true);
        assertEquals(200,preview.statusCode(),preview.body());
        var msg=Map.of("kind","TEACHERS","key","all","title","予約テスト","body","教員向け",
            "priority","NORMAL","publishAt",BASE.plusSeconds(60).toString(),
            "clientKey",java.util.UUID.randomUUID().toString(),"revision",node(preview).path("revision").asText());
        var result=admin.call("POST",url,msg,true);
        assertEquals(200,result.statusCode(),result.body());
        assertFalse(teacher.call("GET",url,null,false).body().contains("予約テスト"));
        clock.advance(61);
        assertTrue(teacher.call("GET",url,null,false).body().contains("予約テスト"));
        assertFalse(a.call("GET",url,null,false).body().contains("予約テスト"));
    }
    @Test void noticeClassIsLimitedToTeacherAndLessonChangesNotifyEnrolledStudents() throws Exception {
        var admin=new Client().login("admin-demo");
        var target=jdbc.queryForMap("SELECT class_id,course_id FROM courses WHERE course_code='DEV-C1'");
        var audience=Map.of("kind","CLASS","key",target.get("class_id").toString());
        String url="/api/notices/preview";
        var own=node(teacher.call("POST",url,audience,true));
        var school=node(admin.call("POST",url,audience,true));
        assertEquals(2,own.path("size").asInt());
        assertTrue(school.path("size").asInt()>own.path("size").asInt());
        var other=new Client().login("teacher-other");
        assertEquals(403,other.call("POST",url,Map.of("kind","COURSE","key",target.get("course_id").toString()),true).statusCode());
        long actor=jdbc.queryForObject("SELECT user_id FROM users WHERE login_id='admin-demo'",Long.class);
        schoolNotices.changed(actor,lesson,Map.of("classroomId","1"),Map.of("classroomId","2"));
        assertTrue(a.call("GET","/api/notices",null,false).body().contains("教室・授業形式が変更されました"));
        assertTrue(b.call("GET","/api/notices",null,false).body().contains("教室・授業形式が変更されました"));
        assertEquals(2,jdbc.queryForObject("SELECT count(*) FROM announcement_recipients WHERE notice_id=(SELECT max(notice_id) FROM announcements)",Integer.class));
    }
}
