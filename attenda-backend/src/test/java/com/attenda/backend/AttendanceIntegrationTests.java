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
        var l=node(admin.call("GET","/api/admin/lessons/"+lesson,null,false));var update=admin.call("PATCH","/api/admin/lessons/"+lesson,Map.of("etag",l.path("etag").asText(),"classroomId",classroom,"seatLayoutVersion",1),true);assertEquals(200,update.statusCode(),update.body());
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
        open();assertEquals(409,admin.call("PUT","/api/admin/lessons/"+lesson+"/seat-assignments",Map.of("items",java.util.List.of()),true).statusCode());assertEquals(403,a.call("GET",path("seats"),null,false).statusCode());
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
}
