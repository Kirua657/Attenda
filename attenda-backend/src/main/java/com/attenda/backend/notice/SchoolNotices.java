package com.attenda.backend.notice;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;

/** Called in the same transaction as the change, with recipients taken from the affected lesson. */
@org.springframework.stereotype.Service
public class SchoolNotices {
    private final JdbcTemplate db;
    private final java.time.Clock clock;

    public SchoolNotices(JdbcTemplate db, java.time.Clock clock) {
        this.db=db;
        this.clock=clock;
    }

    private void post(long actor,String title,String body,List<Long> recipients) {
        if (recipients.isEmpty()) return;
        var now=java.time.OffsetDateTime.now(clock);
        long id=db.queryForObject("""
            INSERT INTO announcements(sender_id,audience,priority,title,body,created_at,publish_at,automatic)
            VALUES(?,'自動通知','NORMAL',?,?,?,?,true) RETURNING notice_id
            """,Long.class,actor,title,body,now,now);
        db.batchUpdate("INSERT INTO announcement_recipients(notice_id,user_id) VALUES(?,?)",
            recipients,500,(ps,user)->{ps.setLong(1,id);ps.setLong(2,user);});
    }

    private static final String USERS="""
        SELECT DISTINCT s.user_id FROM lessons l JOIN course_students cs ON cs.course_id=l.course_id
        JOIN students s USING(student_id) JOIN users u ON u.user_id=s.user_id
        WHERE u.is_active AND u.role='STUDENT' AND s.student_state='ENROLLED'
          AND l.lesson_date>=cs.valid_from AND (cs.valid_until IS NULL OR l.lesson_date<cs.valid_until)
        """;

    public void published(long actor,String month,List<Long> lessons) {
        String markers=String.join(",", Collections.nCopies(lessons.size(),"?"));
        post(actor,month.replace("-","年")+"月の時間割が公開されました","時間割で授業と教室を確認してください。",
            db.queryForList(USERS+" AND l.lesson_id IN ("+markers+")",Long.class,lessons.toArray()));
    }

    public void changed(long actor,long id,Map<String,Object> old,Map<String,Object> saved) {
        String title;
        if ("CANCELLED".equals(saved.get("executionStatus"))) {
            if (old!=null && "CANCELLED".equals(old.get("executionStatus"))) return;
            title="休講のお知らせ";
        } else if (Boolean.TRUE.equals(saved.get("isMakeup")) && (old==null || !Boolean.TRUE.equals(old.get("isMakeup")))) {
            title="補講のお知らせ";
        } else if (old!=null && "CANCELLED".equals(old.get("executionStatus"))) {
            title="休講が取り消されました";
        } else if (old!=null && (!Objects.equals(old.get("classroomId"),saved.get("classroomId")) ||
                   !Objects.equals(old.get("deliveryMode"),saved.get("deliveryMode")))) {
            title="教室・授業形式が変更されました";
        } else return;
        String body=db.queryForObject("""
            SELECT l.lesson_date::text||' '||coalesce(l.period_no||'限','臨時')||'　'||sub.subject_name||
              CASE WHEN l.execution_status='CANCELLED' THEN '' WHEN l.delivery_mode='ONLINE' THEN ' / Web授業'
              ELSE ' / '||coalesce(r.classroom_name,'教室未定') END
            FROM lessons l JOIN courses c USING(course_id) JOIN subjects sub USING(subject_id)
            LEFT JOIN classrooms r ON r.classroom_id=l.classroom_id WHERE l.lesson_id=?
            """,String.class,id);
        post(actor,title,body,db.queryForList(USERS+" AND l.lesson_id=?",Long.class,id));
    }

    public void decided(long actor,long id,String decision) {
        post(actor,"申請が"+("APPROVED".equals(decision)?"承認":"差し戻し")+"されました",
            "出席状況の「全履歴を見る」から申請結果を確認してください。",
            db.queryForList("SELECT submitted_by FROM correction_requests WHERE request_id=?",Long.class,id));
    }
}
