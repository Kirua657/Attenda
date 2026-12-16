package com.attenda.backend.notice;

import com.attenda.backend.auth.*;
import com.attenda.backend.common.*;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/notices")
public class NoticeController {
    private final JdbcTemplate db;
    private final AuthService auth;
    private final Clock clock;

    public NoticeController(JdbcTemplate db, AuthService auth, Clock clock) {
        this.db=db;
        this.auth=auth;
        this.clock=clock;
    }

    private CurrentUser staff(Authentication a) {
        CurrentUser u=auth.current(a);
        if (!u.admin() && !("TEACHER".equals(u.role()) && u.teacherId()!=null)) throw ApiException.forbidden();
        return u;
    }

    private OffsetDateTime now() { return OffsetDateTime.now(clock.withZone(ZoneId.of("Asia/Tokyo"))); }

    // The same scope is used for the picker, the preview and the final recipient snapshot.
    private static final String SCOPE = """
        WITH params AS (SELECT ?::date AS day, ?::bigint AS teacher, ?::boolean AS admin),
        pupils AS (
          SELECT s.student_id,s.user_id,s.student_no,u.display_name
          FROM students s JOIN users u USING(user_id)
          WHERE u.is_active AND u.role='STUDENT' AND s.student_state='ENROLLED'
        ), enrolled AS (
          SELECT p.*,c.course_id,c.course_code,sub.subject_name,cl.class_name,t.term_name,t.academic_year
          FROM pupils p JOIN course_students cs USING(student_id) JOIN courses c USING(course_id)
          JOIN subjects sub USING(subject_id) JOIN classes cl ON cl.class_id=c.class_id
          JOIN academic_terms t USING(term_id) CROSS JOIN params x
          WHERE c.is_active AND (x.admin OR c.teacher_id=x.teacher)
          AND x.day BETWEEN t.starts_on AND t.ends_on
          AND x.day >= cs.valid_from AND (cs.valid_until IS NULL OR x.day < cs.valid_until)
        ), allowed AS (
          SELECT p.* FROM pupils p CROSS JOIN params x
          WHERE x.admin OR EXISTS (SELECT FROM enrolled e WHERE e.student_id=p.student_id)
        ), members AS (
          SELECT p.user_id,cl.* FROM allowed p JOIN class_memberships m USING(student_id)
          JOIN classes cl USING(class_id) CROSS JOIN params x
          WHERE cl.is_active AND x.day>=m.valid_from AND (m.valid_until IS NULL OR x.day<m.valid_until)
        ), targets(kind,key,label,uid) AS (
          SELECT 'COURSE',course_id::text,subject_name||' / '||class_name||'・'||term_name||' ('||course_code||')',user_id FROM enrolled
          UNION ALL SELECT 'STUDENT',student_id::text,student_no||'　'||display_name,user_id FROM allowed
          UNION ALL SELECT 'CLASS',class_id::text,academic_year||'年度 '||class_name,user_id FROM members
          UNION ALL SELECT 'DEPARTMENT',department_name,department_name,user_id FROM members,params WHERE admin AND department_name<>''
          UNION ALL SELECT 'GRADE',grade::text,grade||'年生',user_id FROM members,params WHERE admin
          UNION ALL SELECT 'ALL','all','全学生',user_id FROM pupils,params WHERE admin
          UNION ALL SELECT 'TEACHERS','all','全教員',u.user_id FROM teachers t JOIN users u USING(user_id),params
            WHERE admin AND u.is_active AND t.is_active AND u.role='TEACHER'
        )
        """;

    private Object[] params(CurrentUser u) {
        return new Object[]{now().toLocalDate(),u.teacherId(),u.admin()};
    }

    @GetMapping("/targets")
    public Object targets(Authentication a) {
        return Rows.query(db,SCOPE+"""
            SELECT kind,key,label,count(DISTINCT uid) AS size FROM targets
            GROUP BY kind,key,label ORDER BY kind,label
            """,params(staff(a)));
    }

    public record Message(String kind,String key,String title,String body,String priority,
                          OffsetDateTime publishAt,UUID clientKey,String revision) {}

    private record Audience(String label, List<Long> users, String revision) {}

    private Audience resolve(CurrentUser u, Message m) {
        Object[] args=params(u);
        var rows=Rows.query(db,SCOPE+"""
            SELECT DISTINCT label,uid FROM targets WHERE kind=? AND key=? ORDER BY uid
            """,args[0],args[1],args[2],m.kind(),m.key());
        if (rows.isEmpty()) throw ApiException.forbidden();
        var ids=rows.stream().map(r->((Number)r.get("uid")).longValue()).toList();
        String label=rows.getFirst().get("label").toString();
        String revision=UUID.nameUUIDFromBytes((m.kind()+":"+m.key()+":"+label+ids)
                .getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
        return new Audience(label,ids,revision);
    }

    @PostMapping("/preview")
    public Object preview(Authentication a,@RequestBody Message message) {
        var target=resolve(staff(a),message);
        return Map.of("label",target.label(),"size",target.users().size(),"revision",target.revision());
    }

    @PostMapping
    @Transactional
    public Object send(Authentication a,@RequestBody Message m) {
        var u=staff(a);
        var at=now();
        if (m.title()==null || m.title().isBlank() || m.title().length()>100 ||
            m.body()==null || m.body().isBlank() || m.body().length()>2000 ||
            m.priority()==null || !Set.of("NORMAL","IMPORTANT","URGENT").contains(m.priority()) ||
            m.clientKey()==null) throw ApiException.bad("タイトル・本文・重要度を確認してください。");
        if (m.publishAt()!=null && !m.publishAt().isAfter(at)) throw ApiException.bad("予約日時は未来を指定してください。");
        var target=resolve(u,m);
        if (!target.revision().equals(m.revision()))
            throw ApiException.conflict("AUDIENCE_CHANGED","送信対象が変わりました。もう一度確認してください。");
        var result=db.queryForList("""
            INSERT INTO announcements(sender_id,audience,priority,title,body,created_at,publish_at,client_key)
            VALUES(?,?,?,?,?,?,?,?) ON CONFLICT(sender_id,client_key) DO NOTHING RETURNING notice_id
            """,Long.class,u.id(),target.label(),m.priority(),m.title().strip(),m.body().strip(),at,
            m.publishAt()==null?at:m.publishAt(),m.clientKey());
        if (result.isEmpty()) throw ApiException.conflict("ALREADY_SENT","送信済みです。履歴を確認してください。");
        long id=result.getFirst();
        db.batchUpdate("INSERT INTO announcement_recipients(notice_id,user_id) VALUES(?,?)",
            target.users(),500,(ps,user)->{ps.setLong(1,id);ps.setLong(2,user);});
        return Map.of("noticeId",Long.toString(id),"size",target.users().size());
    }

    @GetMapping("/sent")
    public Object sent(Authentication a) {
        return Rows.query(db,"""
            SELECT n.notice_id,n.title,n.body,n.audience,n.priority,n.publish_at,n.withdrawn_at,
              count(*) AS size,count(r.read_at) AS reads,n.publish_at>? AS scheduled
            FROM announcements n JOIN announcement_recipients r USING(notice_id)
            WHERE n.sender_id=? AND NOT n.automatic GROUP BY n.notice_id ORDER BY n.notice_id DESC
            """,now(),staff(a).id());
    }

    @PostMapping("/{id}/withdraw")
    public Object withdraw(Authentication a,@PathVariable long id) {
        if(db.update("UPDATE announcements SET withdrawn_at=? WHERE notice_id=? AND sender_id=? AND withdrawn_at IS NULL AND NOT automatic",
                now(),id,staff(a).id())!=1) throw ApiException.missing();
        return Map.of("withdrawn",true);
    }

    @GetMapping
    public Object inbox(Authentication a) {
        var user=auth.current(a);
        return Rows.query(db,"""
            SELECT n.notice_id,n.title,n.body,n.priority,n.publish_at,r.read_at,
                CASE WHEN n.automatic THEN 'Attenda' ELSE u.display_name END AS sender
            FROM announcement_recipients r JOIN announcements n USING(notice_id) JOIN users u ON n.sender_id=u.user_id
            WHERE r.user_id=? AND n.publish_at<=? AND n.withdrawn_at IS NULL
            ORDER BY n.publish_at DESC,n.notice_id DESC
            """,user.id(),now());
    }

    @PostMapping("/{id}/read")
    public Object read(Authentication a,@PathVariable long id) {
        var user=auth.current(a);
        return Rows.one(db,"""
            UPDATE announcement_recipients r SET read_at=coalesce(r.read_at,?)
            FROM announcements n WHERE r.notice_id=n.notice_id AND n.notice_id=? AND r.user_id=?
              AND n.publish_at<=? AND n.withdrawn_at IS NULL RETURNING r.read_at
            """,now(),id,user.id(),now());
    }
}
