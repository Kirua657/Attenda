package com.attenda.backend.attendance;

import com.attenda.backend.auth.CurrentUser;
import com.attenda.backend.common.ApiException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.security.GeneralSecurityException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import static com.attenda.backend.attendance.AttendanceDtos.*;

@Service
@Transactional
public class AttendanceService {
    private static final int QR_REFRESH_SECONDS = 15;
    private static final int QR_VALID_SECONDS = 20;
    private final AttendanceRepository repo;
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final AttendanceVerification verification;
    private final byte[] displayKey = new byte[32];
    public AttendanceService(AttendanceRepository repo, Clock clock, JdbcTemplate jdbc, AttendanceVerification verification) {
        this.repo=repo; this.clock=clock; this.jdbc=jdbc; this.verification=verification;
        new SecureRandom().nextBytes(displayKey);
    }
    private OffsetDateTime now() { return OffsetDateTime.now(clock); }
    private static long number(Map<String,Object> row, String key) { return ((Number)row.get(key)).longValue(); }
    private static OffsetDateTime time(Map<String,Object> row, String key) {
        Object v=row.get(key);
        if(v==null) return null;
        return v instanceof OffsetDateTime t ? t : ((Timestamp)v).toInstant().atOffset(ZoneOffset.UTC);
    }
    private void student(CurrentUser u) {
        if(!"STUDENT".equals(u.role()) || u.studentId()==null) throw ApiException.forbidden();
    }
    private void teacher(CurrentUser u) {
        if(!u.admin() && (!"TEACHER".equals(u.role()) || u.teacherId()==null)) throw ApiException.forbidden();
    }
    private Map<String,Object> teacherLesson(CurrentUser u, long id, boolean lock) {
        teacher(u);
        Map<String,Object> lesson=repo.raw(id,lock);
        if(!u.admin() && number(lesson,"teacher_id")!=Long.parseLong(u.teacherId())) throw ApiException.forbidden();
        return lesson;
    }
    public List<Lesson> studentLessons(CurrentUser u, LocalDate day) { student(u); return repo.studentLessons(u,day); }
    public List<Lesson> unfinished(CurrentUser user) {
        teacher(user);
        return repo.unfinished(user,now());
    }
    public List<Lesson> teacherLessons(CurrentUser u, LocalDate day) { teacher(u); return repo.teacherLessons(u,day); }
    public Roster roster(CurrentUser u, long id) { teacherLesson(u,id,false); return new Roster(repo.detail(id),repo.roster(id)); }
    private void requireActive(Map<String,Object> lesson) {
        if (!Boolean.TRUE.equals(jdbc.queryForObject("SELECT is_active FROM courses WHERE course_id=?",
                Boolean.class, number(lesson,"course_id"))))
            throw ApiException.conflict("COURSE_INACTIVE","無効な授業編成です。管理者に確認してください。");
    }

    private void initialize(CurrentUser u, long id, Map<String,Object> l, OpenRequest req, OffsetDateTime instant, String state) {
            validateRule(req,l);
            jdbc.update("""
                UPDATE lessons SET attendance_state=?,execution_status='HELD',attendance_base_at=?,late_after_at=?,
                absent_after_at=?,early_leave_before_at=?,attendance_rule_note=?,attendance_rule_set_by_user_id=?,attendance_rule_set_at=?
                WHERE lesson_id=?
                """,state,req.attendanceBaseAt(),req.lateAfterAt(),req.absentAfterAt(),
                EarlyDeparture.boundary(req.attendanceBaseAt(), time(l,"ends_at")),req.reason().trim(),u.id(),instant,id);
            jdbc.update("""
                INSERT INTO attendances(lesson_id,student_id,status_code,is_late,is_early_leave,version,updated_at)
                SELECT l.lesson_id,cs.student_id,'PENDING',false,false,0,? FROM lessons l
                JOIN course_students cs ON cs.course_id=l.course_id AND cs.valid_from<=l.lesson_date
                  AND (cs.valid_until IS NULL OR l.lesson_date<cs.valid_until)
                WHERE l.lesson_id=? ON CONFLICT (lesson_id,student_id) DO NOTHING
                """,instant,id);
    }

    public Roster recordPast(CurrentUser u, long id, String reason) {
        var lesson = teacherLesson(u,id,true);
        requireActive(lesson);
        var instant = now();
        var start = time(lesson,"starts_at");
        var end = time(lesson,"ends_at");
        if (!"NOT_STARTED".equals(lesson.get("attendance_state")) ||
                "CANCELLED".equals(lesson.get("execution_status")) || instant.isBefore(end))
            throw ApiException.conflict("PAST_ONLY","終了時刻を過ぎた未開始の授業だけ事後入力できます。");
        var late = start.plusMinutes(5).isBefore(end) ? start.plusMinutes(5) : start;
        var rule = new OpenRequest(null,start,late,null,null,"事後入力：" + reason);
        initialize(u,id,lesson,rule,instant,"CLOSED");
        return new Roster(repo.detail(id),repo.roster(id));
    }

    public Qr open(CurrentUser u, long id, OpenRequest req, Set<String> supplied) {
        // 全更新で実施時限を先にロックする。登録・終了・再発行の競合もこの順序にそろえる。
        Map<String,Object> l=teacherLesson(u,id,true);
        requireActive(l);
        OffsetDateTime instant=now();
        String state=(String)l.get("attendance_state");
        if("CANCELLED".equals(l.get("execution_status"))) throw ApiException.conflict("LESSON_CANCELLED","休講の授業は開始できません。");
        if (instant.atZoneSameInstant(java.time.ZoneId.of("Asia/Tokyo")).toLocalDate()
                .isBefore(((java.sql.Date) l.get("lesson_date")).toLocalDate()))
            throw ApiException.conflict("LESSON_NOT_TODAY", "受付は授業当日から開始できます。");
        if(!instant.isBefore(time(l,"ends_at"))) throw ApiException.conflict("LESSON_ENDED","授業の終了時刻を過ぎています。");
        int ttl=req.expiresInSeconds()==null?60:req.expiresInSeconds();
        if(ttl<15 || ttl>300) throw ApiException.bad("QRの有効時間は15〜300秒で指定してください。");
        if("NOT_STARTED".equals(state)) {
            initialize(u,id,l,req,instant,"OPEN");
        } else if("OPEN".equals(state)) {
            if(supplied.stream().anyMatch(k->!"expiresInSeconds".equals(k)))
                throw ApiException.conflict("RULE_LOCKED","受付開始後は判定基準を変更できません。");
        } else throw ApiException.conflict("INVALID_STATE","受付終了後はQRを発行できません。");
        jdbc.update("UPDATE attendance_sessions SET closed_at=? WHERE lesson_id=? AND closed_at IS NULL",instant,id);
        return issueQr(u, id, l, instant, ttl);
    }

    public Qr currentQr(CurrentUser u, long id) {
        Map<String,Object> lesson = teacherLesson(u, id, true);
        OffsetDateTime instant = now();
        if (!"OPEN".equals(lesson.get("attendance_state")) || !instant.isBefore(time(lesson, "ends_at"))) {
            throw ApiException.conflict("ATTENDANCE_CLOSED", "この授業はQRの更新を受け付けていません。");
        }
        var sessions = jdbc.queryForList("""
            SELECT token_hash, display_nonce, opened_at, expires_at FROM attendance_sessions
            WHERE lesson_id=? AND closed_at IS NULL AND expires_at > ?
            ORDER BY session_id DESC LIMIT 1
            """, id, instant);
        if (!sessions.isEmpty()) {
            var session = sessions.getFirst();
            OffsetDateTime opened = time(session, "opened_at");
            if (instant.isBefore(opened.plusSeconds(QR_REFRESH_SECONDS)) && session.get("display_nonce") instanceof UUID nonce) {
                String token = displayToken(nonce);
                if (hash(token).equals(session.get("token_hash"))) {
                    return qr(id, token, opened, time(session, "expires_at"), instant);
                }
            }
        }
        // 自動更新で残る旧QRは元の期限まで、かつ新QRの発行から最大5秒だけ受け付ける。
        jdbc.update("""
            UPDATE attendance_sessions SET expires_at=?
            WHERE lesson_id=? AND closed_at IS NULL AND expires_at>?
            """, instant.plusSeconds(QR_VALID_SECONDS - QR_REFRESH_SECONDS), id,
            instant.plusSeconds(QR_VALID_SECONDS - QR_REFRESH_SECONDS));
        return issueQr(u, id, lesson, instant, QR_VALID_SECONDS);
    }

    private Qr issueQr(CurrentUser u, long id, Map<String,Object> l, OffsetDateTime instant, int ttl) {
        UUID nonce = UUID.randomUUID();
        String token = displayToken(nonce);
        OffsetDateTime expires=instant.plusSeconds(ttl);
        if(expires.isAfter(time(l,"ends_at"))) expires=time(l,"ends_at");
        jdbc.update("""
            INSERT INTO attendance_sessions(lesson_id,token_hash,issued_by_user_id,opened_at,expires_at,display_nonce)
            VALUES (?,?,?,?,?,?)
            """,id,hash(token),u.id(),instant,expires,nonce);
        return qr(id, token, instant, expires, instant);
    }

    private Qr qr(long id, String token, OffsetDateTime opened, OffsetDateTime expires, OffsetDateTime instant) {
        OffsetDateTime refresh = opened.plusSeconds(QR_REFRESH_SECONDS);
        return new Qr(Long.toString(id), "OPEN", token, expires, Duration.between(instant, expires).toMillis(),
            Math.max(0, Duration.between(instant, refresh.isBefore(expires) ? refresh : expires).toMillis()));
    }

    private String displayToken(UUID nonce) {
        try {
            // 生のQRをDBに置かず、同じ稼働中のサーバーで別タブにも同じQRを返す。
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(displayKey, "HmacSHA256"));
            return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(mac.doFinal(nonce.toString().getBytes(StandardCharsets.US_ASCII)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
    private static void validateRule(OpenRequest r, Map<String,Object> l) {
        if(r.attendanceBaseAt()==null || r.lateAfterAt()==null || r.reason()==null || r.reason().isBlank() || r.reason().length()>255)
            throw ApiException.bad("判定基準時刻・遅刻境界・255文字以内の設定理由を入力してください。");
        OffsetDateTime end=time(l,"ends_at");
        LocalDate day=((java.sql.Date)l.get("lesson_date")).toLocalDate();
        if(!r.attendanceBaseAt().atZoneSameInstant(java.time.ZoneId.of("Asia/Tokyo")).toLocalDate().equals(day)
            || !r.lateAfterAt().atZoneSameInstant(java.time.ZoneId.of("Asia/Tokyo")).toLocalDate().equals(day)) throw ApiException.bad("判定基準と遅刻境界は対象の授業日内にしてください。");
        if(r.attendanceBaseAt().isAfter(r.lateAfterAt()) || !r.lateAfterAt().isBefore(end))
            throw ApiException.bad("遅刻境界は判定基準時刻以降、授業終了時刻より前にしてください。");
        if(r.absentAfterAt()!=null && (r.absentAfterAt().isBefore(r.lateAfterAt()) || r.absentAfterAt().isAfter(end)))
            throw ApiException.bad("欠課境界は遅刻境界以降、授業終了時刻以前にしてください。");
        if(r.earlyLeaveBeforeAt()!=null && (r.earlyLeaveBeforeAt().isBefore(r.attendanceBaseAt()) || r.earlyLeaveBeforeAt().isAfter(end)))
            throw ApiException.bad("早退境界は授業時間内にしてください。");
    }
    static String hash(String token) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8))); }
        catch(NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
    public Registration register(CurrentUser u, RegisterRequest req, String browserCookie) {
        student(u);
        if(req.qrToken()==null || !req.qrToken().matches("[A-Za-z0-9_-]{43}")) throw ApiException.bad("このシステムのQRを読み取ってください。");
        String digest=hash(req.qrToken());
        Map<String,Object> session=jdbc.queryForList("SELECT * FROM attendance_sessions WHERE token_hash=?",digest)
            .stream().findFirst().orElseThrow(AttendanceService::expired);
        long id=number(session,"lesson_id");
        Map<String,Object> l=repo.raw(id,true);
        // ロック待ちの間にも失効・期限切れになり得るため、取得後の時刻と行で判定する。
        OffsetDateTime instant=now();
        session=jdbc.queryForMap("SELECT * FROM attendance_sessions WHERE token_hash=?",digest);
        if(!"OPEN".equals(l.get("attendance_state"))) throw ApiException.conflict("ATTENDANCE_CLOSED","この授業の受付は終了しています。");
        if(session.get("closed_at")!=null || instant.isBefore(time(session,"opened_at")) || !instant.isBefore(time(session,"expires_at"))) throw expired();
        LocalDate day=((java.sql.Date)l.get("lesson_date")).toLocalDate();
        if(!repo.eligible(number(l,"course_id"),u.student(),day)) throw new ApiException(HttpStatus.FORBIDDEN,"NOT_ELIGIBLE","この授業の対象者ではありません。");
        Map<String,Object> a=jdbc.queryForList("SELECT * FROM attendances WHERE lesson_id=? AND student_id=?",id,u.student())
            .stream().findFirst().orElseThrow(()->ApiException.conflict("ROSTER_CHANGED","授業対象者が変更されています。教員に確認してください。"));
        if (a.get("registered_at") != null && "PENDING".equals(a.get("status_code")))
            throw ApiException.conflict("TEACHER_REVIEW", "教員が出席を確認中です。再登録は不要です。");
        if(a.get("registered_at")!=null || !"PENDING".equals(a.get("status_code")))
            throw ApiException.conflict("ALREADY_REGISTERED","既に登録されています。出席状況を確認してください。");
        boolean absent=time(l,"absent_after_at")!=null && !instant.isBefore(time(l,"absent_after_at"));
        boolean late=!absent && !instant.isBefore(time(l,"late_after_at"));
        long aid=number(a,"attendance_id");
        String status=absent?"ABSENT":"PRESENT";
        jdbc.update("""
            UPDATE attendances SET status_code=?,is_late=?,registered_at=?,registration_method='QR',qr_session_id=?,
            version=version+1,updated_at=? WHERE attendance_id=?
            """,status,late,instant,number(session,"session_id"),instant,aid);
        verification.recordRegistration(aid, id, u.student(), number(session,"session_id"), instant, browserCookie);
        Lesson detail = repo.detail(id);
        return new Registration(Long.toString(aid), Long.toString(id), status, late, instant,
            detail.subjectName(), detail.periodNo());
    }
    private static ApiException expired() { return new ApiException(HttpStatus.GONE,"QR_EXPIRED","QRの有効期限が切れたか、再発行されています。新しいQRを読み取ってください。"); }
    public Roster verify(CurrentUser u, long attendanceId, String reason) {
        teacher(u);
        long id = jdbc.queryForList("SELECT lesson_id FROM attendances WHERE attendance_id=?", Long.class, attendanceId)
            .stream().findFirst().orElseThrow(ApiException::missing);
        teacherLesson(u, id, true);
        if (reason == null || reason.isBlank()) throw ApiException.bad("本人をどう確認したか入力してください。");
        int updated = jdbc.update("""
            UPDATE attendance_verification_logs
            SET check_state='VERIFIED', reviewed_at=?, reviewed_by_user_id=?, review_reason=?
            WHERE attendance_id=? AND check_state='REVIEW_REQUIRED'
            """, now(), u.id(), reason.trim(), attendanceId);
        if (updated == 0) throw ApiException.conflict("REVIEW_UNAVAILABLE", "この記録には未対応の警告がありません。");
        return new Roster(repo.detail(id), repo.roster(id));
    }
    public Roster close(CurrentUser u, long id) {
        Map<String,Object> l=teacherLesson(u,id,true);
        if(!"OPEN".equals(l.get("attendance_state"))) throw ApiException.conflict("INVALID_STATE","受付中の授業だけ終了できます。");
        OffsetDateTime instant=now();
        jdbc.update("UPDATE attendance_sessions SET closed_at=? WHERE lesson_id=? AND closed_at IS NULL",instant,id);
        jdbc.update("UPDATE lessons SET attendance_state='CLOSED' WHERE lesson_id=?",id);
        return new Roster(repo.detail(id),repo.roster(id));
    }
    public Roster finalizeLesson(CurrentUser u, long id, String revision) {
        Map<String,Object> l=teacherLesson(u,id,true);
        if(!"CLOSED".equals(l.get("attendance_state"))) throw ApiException.conflict("INVALID_STATE","受付終了後、未登録者を確認してから確定してください。");
        OffsetDateTime instant=now();
        if (Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM attendance_verification_logs
                WHERE lesson_id=? AND check_state='NOT_CHECKED')
            """, Boolean.class, id)))
            throw ApiException.conflict("CHECK_PENDING", "本人確認の検査中です。検査完了後に確定してください。");
        var snapshot = new Roster(repo.detail(id), repo.roster(id));
        if (!snapshot.revision().equals(revision))
            throw ApiException.conflict("STALE_ROSTER","名簿が更新されました。最新の内容を確認してから再度確定してください。");
        for(Long aid:jdbc.queryForList("SELECT attendance_id FROM attendances WHERE lesson_id=? AND status_code='PENDING'",Long.class,id)) {
            String before=repo.snapshot(aid);
            jdbc.update("UPDATE attendances SET status_code='ABSENT',is_late=false,is_early_leave=false,version=version+1,updated_at=? WHERE attendance_id=?",instant,aid);
            repo.history(aid,before,"教員確認後の欠課確定",u.id(),instant);
        }
        jdbc.update("UPDATE lessons SET attendance_state='FINALIZED',finalized_at=?,finalized_by_user_id=? WHERE lesson_id=?",instant,u.id(),id);
        return new Roster(repo.detail(id),repo.roster(id));
    }
    public Roster correct(CurrentUser u, long aid, Correction req) {
        teacher(u);
        Long id=jdbc.queryForList("SELECT lesson_id FROM attendances WHERE attendance_id=?",Long.class,aid).stream().findFirst().orElseThrow(ApiException::missing);
        Map<String,Object> l=teacherLesson(u,id,true);
        if("NOT_STARTED".equals(l.get("attendance_state"))) throw ApiException.conflict("INVALID_STATE","受付開始後に訂正してください。");
        if(req.reason()==null || req.reason().isBlank() || req.reason().length()>1000 || req.version()==null || req.version()<0
            || req.isLate()==null || req.isEarlyLeave()==null || req.statusCode()==null
            || !Set.of("PENDING","PRESENT","ABSENT","APPROVED_ABSENCE","SPECIAL_ABSENCE").contains(req.statusCode())) throw ApiException.bad("区分・遅刻早退・更新版・1000文字以内の理由を入力してください。");
        if(!"PRESENT".equals(req.statusCode()) && (req.isLate() || req.isEarlyLeave())) throw ApiException.bad("欠課等の区分へ遅刻・早退を重複して設定できません。");
        Map<String,Object> a=jdbc.queryForMap("SELECT * FROM attendances WHERE attendance_id=?",aid);
        // 特別欠席は使わない運用にした。すでに特別欠席の記録をそのまま直す場合だけ受け付ける
        if("SPECIAL_ABSENCE".equals(req.statusCode()) && !"SPECIAL_ABSENCE".equals(a.get("status_code")))throw ApiException.bad("特別欠席は新しく設定できません。");
        if("FINALIZED".equals(l.get("attendance_state")) && "PENDING".equals(req.statusCode()))throw ApiException.conflict("INVALID_STATE","確定済みの授業を未確認へ戻せません。");
        if(number(a,"version")!=req.version()) throw ApiException.conflict("STALE_VERSION","他の操作で更新されています。一覧を再取得してください。");
        OffsetDateTime instant=now(), registered=time(a,"registered_at");
        if(req.isEarlyLeave() && req.leftAt()==null)throw ApiException.bad("早退時は退出時刻が必要です。");
        OffsetDateTime start = time(l,"attendance_base_at");
        if (start == null) start = time(l,"starts_at");
        OffsetDateTime end = time(l,"ends_at");
        if(req.leftAt()!=null && (!"PRESENT".equals(req.statusCode()) || req.leftAt().isAfter(instant) || req.leftAt().isBefore(start)
            || req.leftAt().isAfter(end) || ("QR".equals(a.get("registration_method")) && registered!=null && req.leftAt().isBefore(registered)))) throw ApiException.bad("退出時刻は判定基準から授業終了までの確認済み時刻にしてください。");
        if (req.isEarlyLeave() && !req.leftAt().isBefore(end)) throw ApiException.bad("早退の退出時刻は授業終了時刻より前にしてください。");
        String status = EarlyDeparture.status(req.statusCode(), req.isEarlyLeave(), req.leftAt(), EarlyDeparture.boundary(start, end));
        String before=repo.snapshot(aid);
        if(registered==null && "PRESENT".equals(req.statusCode())) registered=instant;
        jdbc.update("""
            UPDATE attendances SET status_code=?,is_late=?,is_early_leave=?,left_at=?,registered_at=?,remarks=?,
              registration_method=CASE WHEN registration_method IS NULL AND ?::timestamptz IS NOT NULL THEN 'MANUAL' ELSE registration_method END,
              version=version+1,updated_at=? WHERE attendance_id=? AND version=?
            """,status,req.isLate(),req.isEarlyLeave(),req.leftAt(),registered,req.remarks(),registered,instant,aid,req.version());
        repo.history(aid,before,req.reason().trim(),u.id(),instant);
        return new Roster(repo.detail(id),repo.roster(id));
    }
}
