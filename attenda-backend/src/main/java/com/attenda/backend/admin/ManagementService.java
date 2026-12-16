package com.attenda.backend.admin;

import com.attenda.backend.notice.SchoolNotices;
import com.attenda.backend.auth.CurrentUser;
import com.attenda.backend.common.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.util.*;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import static com.attenda.backend.admin.AdminCatalog.*;

@Service
@Transactional
public class ManagementService {
    private final SchoolNotices notices;
    private final JdbcTemplate jdbc;private final PasswordEncoder encoder;
    /** V9で用意した本館・別館の教室（例：本館702、別館101、本館702・703大広間）。 */
    private static final SecureRandom RANDOM=new SecureRandom();
    /** 初期パスワードに使う文字。見間違えやすい 0/O・1/l/I は使わない。 */
    private static final String PASSWORD_CHARS="ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789";
    /** 学生の初期パスワード（12文字。英大文字・英小文字・数字を必ず含む）。初回ログインで本人が変更する。 */
    static String initialPassword(){
        while(true){
            StringBuilder b=new StringBuilder();for(int i=0;i<12;i++)b.append(PASSWORD_CHARS.charAt(RANDOM.nextInt(PASSWORD_CHARS.length())));
            String s=b.toString();
            if(s.chars().anyMatch(Character::isDigit)&&s.chars().anyMatch(Character::isUpperCase)&&s.chars().anyMatch(Character::isLowerCase))return s;
        }
    }
    private static final java.util.regex.Pattern FIXED_ROOM=java.util.regex.Pattern.compile("(本館|別館)\\d{3}|本館702・703大広間");
    public ManagementService(JdbcTemplate jdbc,PasswordEncoder encoder, SchoolNotices notices) {
        this.notices=notices;
        this.jdbc=jdbc;this.encoder=encoder;}
    public void admin(CurrentUser u){if(!u.admin())throw ApiException.forbidden();}
    private Resource resource(String name){Resource r=ALL.get(name);if(r==null)throw ApiException.missing();return r;}
    public List<Resource> schema(CurrentUser u){admin(u);return List.copyOf(ALL.values());}
    private String select(Resource r){
        // 今日時点で所属しているクラス（学生管理のクラス別表示に使う）
        if(r.name().equals("students"))return "SELECT r.*,u.login_id,u.display_name,u.is_active,cm.class_id current_class_id,cm.class_name current_class_name,cm.attendance_no current_attendance_no FROM students r JOIN users u ON u.user_id=r.user_id"
            +" LEFT JOIN LATERAL (SELECT m.class_id,c.class_name,m.attendance_no FROM class_memberships m JOIN classes c ON c.class_id=m.class_id WHERE m.student_id=r.student_id AND m.valid_from<=CURRENT_DATE AND (m.valid_until IS NULL OR m.valid_until>CURRENT_DATE) ORDER BY m.valid_from DESC LIMIT 1) cm ON true";
        if(r.name().equals("teachers"))return "SELECT r.teacher_id,r.user_id,r.teacher_code,u.login_id,u.display_name,(u.is_active AND r.is_active) is_active FROM teachers r JOIN users u ON u.user_id=r.user_id";
        if(r.name().equals("courses"))return "SELECT r.*,s.subject_name,t.term_name,cl.class_name FROM courses r JOIN subjects s ON s.subject_id=r.subject_id JOIN academic_terms t ON t.term_id=r.term_id JOIN classes cl ON cl.class_id=r.class_id";
        if(r.name().equals("lessons"))return "SELECT r.*,s.subject_name,c.course_code FROM lessons r JOIN courses c ON c.course_id=r.course_id JOIN subjects s ON s.subject_id=c.subject_id";
        if(r.name().equals("class-memberships"))return "SELECT r.*,u.display_name,s.student_no,c.class_name FROM class_memberships r JOIN students s ON s.student_id=r.student_id JOIN users u ON u.user_id=s.user_id JOIN classes c ON c.class_id=r.class_id";
        if(r.name().equals("course-students"))return "SELECT r.*,u.display_name,s.student_no,c.course_code FROM course_students r JOIN students s ON s.student_id=r.student_id JOIN users u ON u.user_id=s.user_id JOIN courses c ON c.course_id=r.course_id";
        return "SELECT r.* FROM "+r.table()+" r";
    }
    private Map<String,Object> clean(Resource r,Map<String,Object> row){
        // Password hashes and credentials are never selected. Account passwords are input-only.
        row.remove("password");row.remove("passwordHash");row.put("id",String.valueOf(row.get(Input.camel(r.id()))));
        String label=switch(r.name()){
            case "students" -> row.get("studentNo")+" "+row.get("displayName");case "teachers" -> row.get("teacherCode")+" "+row.get("displayName");
            case "classes" -> row.get("academicYear")+"年度 "+row.get("className");case "academic-terms" -> row.get("academicYear")+"年度 "+row.get("termName");
            case "subjects" -> row.get("subjectCode")+" "+row.get("subjectName");case "subject-types" -> String.valueOf(row.get("typeName"));
            case "courses" -> row.get("courseCode")+" "+row.get("subjectName")+" / "+row.get("termName")+" / "+row.get("className");case "classrooms" -> String.valueOf(row.get("classroomName"));case "periods" -> row.get("periodNo")+"時限";
            case "lessons" -> row.get("lessonDate")+" "+row.get("periodNo")+"時限 / "+row.get("subjectName")+" / "+row.get("courseCode");
            case "class-memberships" -> row.get("className")+" / "+row.get("studentNo")+" "+row.get("displayName");
            case "course-students" -> row.get("courseCode")+" / "+row.get("studentNo")+" "+row.get("displayName");default -> "#"+row.get("id");};
        row.put("label",label);row.put("etag",etag(row));return row;
    }
    private String etag(Map<String,Object> row){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(new TreeMap<>(row).toString().getBytes(StandardCharsets.UTF_8)));}catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}}
    public Map<String,Object> list(CurrentUser u,String name,int page,int pageSize,String q){return list(u,name,page,pageSize,q,"");}
    /** classId は学生とクラス所属で使う。学生：数字ならそのクラスに今日所属している学生、"none" ならどのクラスにも所属していない学生。クラス所属：そのクラスの所属（期間に関係なく全件）。 */
    public Map<String,Object> list(CurrentUser u,String name,int page,int pageSize,String q,String classId){
        admin(u);Resource r=resource(name);if(page<1||pageSize<1||pageSize>200)throw ApiException.bad("ページは1以上、件数は1〜200で指定してください。");
        if(q==null)q="";if(q.length()>100)throw ApiException.bad("検索文字数は100文字以内です。");
        String search=q.toLowerCase(Locale.ROOT);
        // The selected resource is allow-listed. Text search uses a bound value, never an SQL fragment.
        String extra=switch(name){case "students"->",u.display_name,u.login_id,cm.class_name";case "teachers"->",u.display_name,u.login_id";case "class-memberships"->",u.display_name,s.student_no,c.class_name";case "course-students"->",u.display_name,s.student_no,c.course_code";case "courses"->",s.subject_name,t.term_name,cl.class_name";case "lessons"->",s.subject_name,c.course_code";default->"";};
        String base=select(r);String where=" WHERE lower(concat_ws(' ',row_to_json(r)::text"+extra+")) LIKE ?";
        List<Object> filter=new ArrayList<>(List.of("%"+search+"%"));String order=" ORDER BY r."+r.id()+" DESC";
        if(classId!=null&&!classId.isBlank()){
            if(name.equals("class-memberships")){
                try{filter.add(Long.parseLong(classId));}catch(NumberFormatException e){throw ApiException.bad("クラスを確認してください。");}
                where+=" AND r.class_id=?";order=" ORDER BY r.attendance_no, r.valid_from DESC, r.membership_id DESC";
            }
            else if(!name.equals("students"))throw ApiException.bad("クラスで絞り込めるのは学生とクラス所属だけです。");
            else if(classId.equals("none"))where+=" AND cm.class_id IS NULL";
            else{where+=" AND cm.class_id=?";try{filter.add(Long.parseLong(classId));}catch(NumberFormatException e){throw ApiException.bad("クラスを確認してください。");}order=" ORDER BY cm.attendance_no, r.student_id";}
        }
        Object[] params=filter.toArray();
        long total=jdbc.queryForObject("SELECT count(*) FROM ("+base+where+") x",Long.class,params);
        List<Object> args=new ArrayList<>(Arrays.asList(params));args.add(pageSize);args.add(((long)page-1)*pageSize);
        List<Map<String,Object>> rows=Rows.query(jdbc,base+where+order+" LIMIT ? OFFSET ?",args.toArray());rows.forEach(x->clean(r,x));
        return Map.of("items",rows,"total",total,"page",page,"pageSize",pageSize);
    }
    public Map<String,Object> get(CurrentUser u,String name,long id){admin(u);Resource r=resource(name);return clean(r,Rows.one(jdbc,select(r)+" WHERE r."+r.id()+"=?",id));}
    private Map<String,Object> parse(Resource r,Map<String,Object> body,boolean creating){
        Set<String> allowed=r.fields().stream().map(Field::name).collect(Collectors.toSet());allowed.add("etag");
        if(body.keySet().stream().anyMatch(k->!allowed.contains(k)))throw ApiException.bad("保存できない項目が含まれています。");
        Map<String,Object> out=new LinkedHashMap<>();
        for(Field f:r.fields()){
            if(!creating&&f.createOnly()){if(body.containsKey(f.name()))throw ApiException.bad("認証情報は新規作成時だけ指定できます。");continue;}
            if(!body.containsKey(f.name())){if(creating&&f.required())throw ApiException.bad(f.label()+"は必須です。");continue;}
            Object v=body.get(f.name());if(v==null){if(f.required())throw ApiException.bad(f.label()+"は必須です。");out.put(f.name(),null);continue;}
            try{
                switch(f.type()){
                    case "number" -> {Integer n=Input.integer(body,f.name(),true);if(n<f.min()||n>f.max())throw ApiException.bad(f.label()+"の範囲を確認してください。");v=n;}
                    case "checkbox" -> v=Input.bool(body,f.name(),true);
                    case "reference" -> {long id=Input.id(v);Resource target=resource(f.reference());if(!Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM "+target.table()+" WHERE "+target.id()+"=?)",Boolean.class,id)))throw ApiException.bad(f.label()+"が存在しません。");v=id;}
                    case "date" -> v=Input.day(Input.text(body,f.name(),20,true));
                    case "datetime-local" -> v=Input.time(body,f.name(),true);
                    case "time" -> v=LocalTime.parse(Input.text(body,f.name(),20,true));
                    case "password" -> {if(!(v instanceof String s)||s.isBlank()||s.length()<12||s.getBytes(StandardCharsets.UTF_8).length>72)throw ApiException.bad("初期パスワードは12文字以上・UTF-8で72バイト以内です。");}
                    default -> {v=Input.text(body,f.name(),f.maxLength(),f.required());if(!f.choices().isEmpty()&&!f.choices().contains(v))throw ApiException.bad(f.label()+"の選択肢を確認してください。");}
                }
            }catch(DateTimeException e){throw ApiException.bad(f.label()+"を確認してください。");}
            out.put(f.name(),v);
        }return out;
    }
    private static long number(Map<String,Object> row,String key){return Long.parseLong(String.valueOf(row.get(key)));}
    private static LocalDate day(Map<String,Object> row,String key){Object v=row.get(key);return v==null?null:LocalDate.parse(v.toString());}
    private static boolean eligible(Map<String,Object> row,LocalDate date){return !date.isBefore(day(row,"validFrom"))&&(row.get("validUntil")==null||date.isBefore(day(row,"validUntil")));}
    private void validate(Resource r,Map<String,Object> v,long id,Map<String,Object> old){
        if (r.name().equals("calendar-events") && day(v,"startsOn").isAfter(day(v,"endsOn")))
            throw ApiException.bad("最終日は開始日以降を指定してください。");
        if(v.containsKey("requiredNumerator")&&number(v,"requiredNumerator")>number(v,"requiredDenominator"))throw ApiException.bad("必要率の分子は分母以下です。");
        if(v.containsKey("validFrom")&&v.get("validUntil")!=null&&!day(v,"validFrom").isBefore(day(v,"validUntil")))throw ApiException.bad("終了日は開始日より後にしてください。");
        if(r.name().equals("academic-terms")&&day(v,"startsOn").isAfter(day(v,"endsOn")))throw ApiException.bad("学期の日付を確認してください。");
        if(r.name().equals("periods")&&!LocalTime.parse(v.get("startTime").toString()).isBefore(LocalTime.parse(v.get("endTime").toString())))throw ApiException.bad("終了時刻は開始時刻より後にしてください。");
        if(r.name().equals("courses")&&id>0){
            jdbc.queryForList("SELECT lesson_id FROM lessons WHERE course_id=? ORDER BY lesson_id FOR UPDATE",id);
            if(Boolean.FALSE.equals(v.get("isActive"))&&jdbc.queryForObject("SELECT count(*) FROM lessons WHERE course_id=? AND attendance_state='OPEN'",Integer.class,id)>0)throw ApiException.conflict("COURSE_OPEN","受付中の授業があるため無効化できません。");
            Set<String> locked=Set.of("subjectId","termId","classId","teacherId","requiredNumerator","requiredDenominator","lateConversionCount","earlyConversionCount");
            boolean changes=v.entrySet().stream().anyMatch(x->locked.contains(x.getKey())&&!Objects.toString(x.getValue(),"").equals(Objects.toString(old.get(x.getKey()),"")));
            if(changes&&Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM lessons WHERE course_id=? AND attendance_state<>'NOT_STARTED')",Boolean.class,id)))throw ApiException.conflict("RULE_LOCKED","開始済み授業の授業編成・適用ルールは変更できません。別の授業編成を作成してください。");
        }
        if(r.name().equals("class-memberships")){
            jdbc.queryForMap("SELECT student_id FROM students WHERE student_id=? FOR UPDATE",number(v,"studentId"));
            jdbc.queryForMap("SELECT class_id FROM classes WHERE class_id=? FOR UPDATE",number(v,"classId"));
            if(old!=null){
                List<Map<String,Object>> past=Rows.query(jdbc,"SELECT l.lesson_date FROM lessons l JOIN courses c ON c.course_id=l.course_id JOIN course_students cs ON cs.course_id=c.course_id AND cs.student_id=? WHERE c.class_id=? AND l.attendance_state<>'NOT_STARTED'",number(old,"studentId"),number(old,"classId"));
                for(Map<String,Object> l:past)if(eligible(old,day(l,"lessonDate"))&&(!eligible(v,day(l,"lessonDate"))||number(old,"studentId")!=number(v,"studentId")||number(old,"classId")!=number(v,"classId")||number(old,"attendanceNo")!=number(v,"attendanceNo")))throw ApiException.conflict("MEMBERSHIP_LOCKED","開始済み授業の出席番号・所属は保持してください。将来の所属は期間を区切って追加してください。");
            }
            Integer count=jdbc.queryForObject("""
                SELECT count(*) FROM class_memberships WHERE membership_id<>? AND
                (student_id=? OR (class_id=? AND attendance_no=?)) AND valid_from<COALESCE(?::date,'infinity'::date)
                AND COALESCE(valid_until,'infinity'::date)>?::date
                """,Integer.class,id,number(v,"studentId"),number(v,"classId"),number(v,"attendanceNo"),v.get("validUntil"),v.get("validFrom"));
            if(count>0)throw ApiException.conflict("MEMBERSHIP_OVERLAP","学生の所属期間または同じクラスの出席番号が重複します。");
        }
        if(r.name().equals("course-students")){
            long course=number(v,"courseId");jdbc.queryForMap("SELECT course_id FROM courses WHERE course_id=? FOR UPDATE",course);
            jdbc.queryForList("SELECT lesson_id FROM lessons WHERE course_id=? ORDER BY lesson_id FOR UPDATE",course);
            if(old!=null&&(number(old,"courseId")!=course||number(old,"studentId")!=number(v,"studentId")))throw ApiException.bad("対象授業と学生は変更せず、期間を終了して別の対象者を登録してください。");
            for (var assigned : Rows.query(jdbc,"""
                SELECT l.lesson_date FROM lessons l JOIN seat_assignments s USING(lesson_id)
                WHERE l.course_id=? AND s.student_id=? AND l.attendance_state='NOT_STARTED'
                """,course,number(v,"studentId"))) {
                if (!eligible(v,day(assigned,"lessonDate")))
                    throw ApiException.conflict("SEATS_ASSIGNED", assigned.get("lessonDate")+"の座席割当を解除してから対象期間を変更してください。");
            }
            for(Map<String,Object> lesson:Rows.query(jdbc,"SELECT lesson_date FROM lessons WHERE course_id=? AND attendance_state<>'NOT_STARTED'",course)){
                LocalDate date=day(lesson,"lessonDate");if(eligible(v,date)!=(old!=null&&eligible(old,date)))throw ApiException.conflict("ROSTER_LOCKED","開始済み授業の対象期間は変更できません。");
            }
        }
        if(r.name().equals("lessons"))validateLesson(v,id,old);
        if(r.name().equals("periods")&&old!=null&&number(v,"periodNo")!=number(old,"periodNo"))throw ApiException.bad("時限番号は変更できません。別の時限として新規登録してください。");
    }
    private void validateLesson(Map<String,Object> v,long id,Map<String,Object> old){
        if(old!=null&&!"NOT_STARTED".equals(old.get("attendanceState")))throw ApiException.conflict("RULE_LOCKED","開始済み授業の予定・担当・座席・休講情報は変更できません。");
        OffsetDateTime start=OffsetDateTime.parse(v.get("startsAt").toString()),end=OffsetDateTime.parse(v.get("endsAt").toString());
        LocalDate date=day(v,"lessonDate");ZoneId zone=ZoneId.of("Asia/Tokyo");
        if(!start.isBefore(end)||!start.atZoneSameInstant(zone).toLocalDate().equals(date)||!end.atZoneSameInstant(zone).toLocalDate().equals(date))throw ApiException.bad("開始・終了は実施日の日本時間内で、開始より終了を後にしてください。");
        Map<String,Object> course=Rows.one(jdbc,"SELECT c.*,t.starts_on,t.ends_on FROM courses c JOIN academic_terms t ON t.term_id=c.term_id WHERE course_id=?",number(v,"courseId"));
        if(date.isBefore(day(course,"startsOn"))||date.isAfter(day(course,"endsOn")))throw ApiException.bad("実施日は学期の範囲内にしてください。");
        if(v.get("timetableId")!=null&&!Objects.equals(jdbc.queryForObject("SELECT course_id FROM timetables WHERE timetable_id=?",Long.class,number(v,"timetableId")),number(v,"courseId")))throw ApiException.bad("時間割と開講授業が一致しません。");
        if(v.get("classroomId")!=null&&!Boolean.TRUE.equals(jdbc.queryForObject("SELECT uses_seats FROM classrooms WHERE classroom_id=?",Boolean.class,number(v,"classroomId"))))v.put("seatLayoutVersion",null);
        else if(v.get("classroomId")==null){v.put("seatLayoutVersion",null);}else{
            if(v.get("seatLayoutVersion")==null)throw ApiException.bad("教室の配置版を指定してください。");
            if(!Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM seats WHERE classroom_id=? AND layout_version=?)",Boolean.class,number(v,"classroomId"),number(v,"seatLayoutVersion"))))throw ApiException.bad("この教室の配置版がありません。座席管理で先に作成してください。");
        }
        if("CANCELLED".equals(v.get("executionStatus"))){if(v.get("cancellationScope")==null||v.get("cancellationNote")==null||v.get("cancellationNote").toString().isBlank()||"COUNT".equals(v.get("planTreatment")))throw ApiException.bad("休講範囲・理由と予定数の取扱いを指定してください。");}
        else if(!"COUNT".equals(v.get("planTreatment"))||v.get("cancellationScope")!=null||v.get("cancellationNote")!=null)throw ApiException.bad("通常授業は予定数をCOUNTとし、休講範囲・理由を空欄にしてください。");
        boolean makeup=Boolean.TRUE.equals(v.get("isMakeup"));
        if(id>0&&jdbc.queryForObject("SELECT count(*) FROM lessons WHERE makeup_for_lesson_id=?",Integer.class,id)>0&&(!"CANCELLED".equals(v.get("executionStatus"))||!"REPLACE".equals(v.get("planTreatment"))||number(old,"courseId")!=number(v,"courseId")))throw ApiException.conflict("MAKEUP_LINKED","補講の振替元は休講・REPLACE・同じ開講授業のまま保持してください。");
        if(makeup!=(v.get("makeupForLessonId")!=null))throw ApiException.bad("補講は振替元の休講授業を指定してください。");
        if(makeup){Map<String,Object> source=Rows.one(jdbc,"SELECT * FROM lessons WHERE lesson_id=? FOR UPDATE",number(v,"makeupForLessonId"));
            if(number(source,"lessonId")==id||Boolean.TRUE.equals(source.get("isMakeup"))||number(source,"courseId")!=number(v,"courseId")||!"CANCELLED".equals(source.get("executionStatus"))||!"REPLACE".equals(source.get("planTreatment")))throw ApiException.bad("同じ開講授業の、REPLACEに指定した元の休講を選んでください。");
            if(jdbc.queryForObject("SELECT count(*) FROM lessons WHERE makeup_for_lesson_id=? AND lesson_id<>?",Integer.class,number(v,"makeupForLessonId"),id)>0)throw ApiException.conflict("MAKEUP_DUPLICATE","この休講には既に補講があります。");
        }
        if(old!=null&&(number(old,"courseId")!=number(v,"courseId") || !date.equals(day(old,"lessonDate")) || !Objects.equals(old.get("classroomId"),Objects.toString(v.get("classroomId"),null))||!Objects.toString(old.get("seatLayoutVersion"),"").equals(Objects.toString(v.get("seatLayoutVersion"),"")))&&jdbc.queryForObject("SELECT count(*) FROM seat_assignments WHERE lesson_id=?",Integer.class,id)>0)throw ApiException.conflict("SEATS_ASSIGNED","先にこの授業の座席割当を空にしてから授業・日付・教室・配置版を変更してください。");
        checkSchedule(v, id, start, end);
    }

    // Take the same transaction lock before locking individual lesson or roster rows.
    void lockSchedule() {
        jdbc.execute("SELECT pg_advisory_xact_lock(19671209)");
    }

    private void checkSchedule(Map<String,Object> lesson, long id, OffsetDateTime start, OffsetDateTime end) {
        long course = number(lesson,"courseId");
        LocalDate date = day(lesson,"lessonDate");
        Long room = lesson.get("classroomId") == null ? null : number(lesson,"classroomId");
        String conflict = jdbc.queryForObject("""
            WITH busy AS (
                SELECT lesson_id, course_id, teacher_id, classroom_id, lesson_date FROM lessons
                WHERE lesson_id <> ? AND execution_status <> 'CANCELLED' AND starts_at < ? AND ends_at > ?
            )
            SELECT CASE
                WHEN EXISTS (SELECT FROM lessons WHERE lesson_id <> ? AND course_id = ? AND starts_at = ?)
                    THEN '同じ授業がこの開始時刻に登録済みです。'
                WHEN ? = 'CANCELLED' THEN NULL
                WHEN EXISTS (SELECT FROM busy WHERE teacher_id = ?) THEN '担当教員の予定が重なっています。'
                WHEN EXISTS (SELECT FROM busy WHERE classroom_id = ?) THEN '教室が使用中です。'
                WHEN EXISTS (
                    SELECT FROM busy JOIN course_students other ON other.course_id = busy.course_id
                    JOIN course_students mine ON mine.student_id = other.student_id
                    WHERE mine.course_id = ? AND mine.valid_from <= ? AND (mine.valid_until IS NULL OR mine.valid_until > ?)
                    AND other.valid_from <= busy.lesson_date AND (other.valid_until IS NULL OR other.valid_until > busy.lesson_date)
                ) THEN '履修者の予定が重なっています。'
            END
            """, String.class, id,end,start,id,course,start,lesson.get("executionStatus"),
            number(lesson,"teacherId"),room,course,date,date);
        if (conflict != null) {
            String time = lesson.get("periodNo") == null
                ? start.atZoneSameInstant(ZoneId.of("Asia/Tokyo")).toLocalTime().toString()
                : lesson.get("periodNo")+"限";
            throw ApiException.conflict("SLOT_CONFLICT", date+" "+time+"　"+conflict);
        }
    }

    public Map<String,Object> save(CurrentUser u,String name,Long id,Map<String,Object> body){
        admin(u);Resource r=resource(name);Map<String,Object> old=null;
        if (Set.of("lessons","course-students","courses","class-memberships","classes").contains(name)) lockSchedule();
        if(id!=null){jdbc.queryForList("SELECT "+r.id()+" FROM "+r.table()+" WHERE "+r.id()+"=? FOR UPDATE",id).stream().findFirst().orElseThrow(ApiException::missing);old=get(u,name,id);if(!Objects.equals(body.get("etag"),old.get("etag")))throw ApiException.conflict("STALE_VERSION","他の操作で更新されています。再取得してください。");}
        Map<String,Object> changed=parse(r,body,id==null);if(changed.isEmpty())throw ApiException.bad("変更項目がありません。");
        // 校舎の教室名は座席管理の建物図と対応しているため、名前を変えると図から選べなくなる。
        if(name.equals("classrooms"))checkClassroom(old,changed);
        Map<String,Object> v=new LinkedHashMap<>();if(old!=null)v.putAll(old);v.putAll(changed);validate(r,v,id==null?0:id,old);
        // 学生の初期パスワードは管理者が決めず自動で作る。作成時の応答で1回だけ返す。
        String generated=id==null&&name.equals("students")?initialPassword():null;if(generated!=null)v.put("password",generated);
        if(name.equals("students")||name.equals("teachers")){
            boolean teacher=name.equals("teachers");long user;
            if(id==null){user=jdbc.queryForObject("INSERT INTO users(login_id,password_hash,display_name,role,is_active,created_at,updated_at,password_change_required) VALUES (?,?,?,?,?,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP,true) RETURNING user_id",Long.class,v.get("loginId"),encoder.encode((String)v.get("password")),v.get("displayName"),teacher?"TEACHER":"STUDENT",v.get("isActive"));
                id=teacher?jdbc.queryForObject("INSERT INTO teachers(user_id,teacher_code,is_active) VALUES (?,?,?) RETURNING teacher_id",Long.class,user,v.get("teacherCode"),v.get("isActive")):jdbc.queryForObject("INSERT INTO students(user_id,student_no,student_state) VALUES (?,?,?) RETURNING student_id",Long.class,user,v.get("studentNo"),v.get("studentState"));
            }else{user=number(old,"userId");jdbc.update("UPDATE users SET display_name=?,is_active=?,updated_at=CURRENT_TIMESTAMP WHERE user_id=?",v.get("displayName"),v.get("isActive"),user);
                if(teacher)jdbc.update("UPDATE teachers SET teacher_code=?,is_active=? WHERE teacher_id=?",v.get("teacherCode"),v.get("isActive"),id);else jdbc.update("UPDATE students SET student_no=?,student_state=? WHERE student_id=?",v.get("studentNo"),v.get("studentState"),id);
            }
        }else{
            Map<String,Object> db=new LinkedHashMap<>();for(Field f:r.fields())if(v.containsKey(f.name())){Object value=v.get(f.name());if(value!=null&&f.type().equals("reference"))value=Long.parseLong(value.toString());db.put(Input.snake(f.name()),value);}
            if(name.equals("classrooms")&&id==null)db.put("current_layout_version",1);
            if(name.equals("lessons")){db.put("late_after_at",v.get("startsAt"));if(id==null)db.put("attendance_state","NOT_STARTED");}
            if(id==null){String columns=String.join(",",db.keySet());String marks=String.join(",",Collections.nCopies(db.size(),"?"));id=jdbc.queryForObject("INSERT INTO "+r.table()+"("+columns+") VALUES ("+marks+") RETURNING "+r.id(),Long.class,db.values().toArray());}
            else {if(name.equals("periods"))db.remove("period_no");List<Object> args=new ArrayList<>(db.values());args.add(id);jdbc.update("UPDATE "+r.table()+" SET "+db.keySet().stream().map(k->k+"=?").collect(Collectors.joining(","))+" WHERE "+r.id()+"=?",args.toArray());}
        }
        jdbc.update("INSERT INTO admin_activity(actor_id,resource_label,target_id,operation) VALUES(?,?,?,?)",
            u.id(),r.label(),id,old==null?"登録":name.equals("lessons") && number(old,"teacherId")!=number(v,"teacherId")?"担当変更":"更新");
        Map<String,Object> saved=get(u,name,id);
        if (name.equals("lessons")) notices.changed(u.id(),id,old,saved);
        if(generated!=null){saved=new LinkedHashMap<>(saved);saved.put("initialPassword",generated);}
        return saved;
    }
    public void deleteLesson(CurrentUser user, long id, String etag) {
        admin(user);
        lockSchedule();
        Rows.one(jdbc, "SELECT lesson_id FROM lessons WHERE lesson_id=? FOR UPDATE", id);
        Map<String,Object> lesson = get(user, "lessons", id);
        if (!Objects.equals(etag, lesson.get("etag"))) {
            throw ApiException.conflict("STALE_VERSION", "他の操作で更新されています。時間割を再読み込みしてください。");
        }
        if (!"NOT_STARTED".equals(lesson.get("attendanceState")) || !"PLANNED".equals(lesson.get("executionStatus"))) {
            throw ApiException.conflict("RULE_LOCKED", "削除できるのは、出席受付前の実施予定の授業です。");
        }
        boolean hasRecords = Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS (SELECT FROM attendances WHERE lesson_id=?)
                OR EXISTS (SELECT FROM attendance_sessions WHERE lesson_id=?)
                OR EXISTS (SELECT FROM attendance_verification_logs WHERE lesson_id=?)
                OR EXISTS (SELECT FROM lessons WHERE makeup_for_lesson_id=?)
            """, Boolean.class, id, id, id, id));
        if (hasRecords || Boolean.TRUE.equals(lesson.get("isMakeup"))) {
            throw ApiException.conflict("LESSON_IN_USE", "出席記録または補講との関連がある授業は削除できません。");
        }
        jdbc.update("DELETE FROM seat_assignments WHERE lesson_id=?", id);
        jdbc.update("DELETE FROM lessons WHERE lesson_id=?", id);
        jdbc.update("INSERT INTO admin_activity(actor_id,resource_label,target_id,operation) VALUES(?,?,?,?)",
            user.id(), resource("lessons").label(), id, "削除");
    }

    /** 本館・別館の教室は固定。名前の変更・同じ形式の名前での新規登録・座席なしへの変更はできない。 */
    private void checkClassroom(Map<String,Object> old,Map<String,Object> changed){
        boolean fixed=old!=null&&FIXED_ROOM.matcher(String.valueOf(old.get("classroomName"))).matches();
        Object newName=changed.get("classroomName");
        if(fixed&&newName!=null&&!newName.equals(old.get("classroomName")))throw ApiException.bad("本館・別館の教室名は変更できません。");
        if(!fixed&&newName!=null&&FIXED_ROOM.matcher(newName.toString()).matches())throw ApiException.bad("本館・別館の教室は登録済みです。建物図から選んでください。");
        if(fixed&&Boolean.FALSE.equals(changed.get("usesSeats")))throw ApiException.bad("本館・別館の教室は座席を使います。");
    }
    /** イレギュラーな教室だけ削除できる。授業や時間割で使った教室は記録を残すため削除せず、無効にする。 */
    public void deleteClassroom(CurrentUser u,long id){
        admin(u);
        String roomName=jdbc.queryForList("SELECT classroom_name FROM classrooms WHERE classroom_id=? FOR UPDATE",String.class,id).stream().findFirst().orElseThrow(ApiException::missing);
        if(FIXED_ROOM.matcher(roomName).matches())throw ApiException.bad("本館・別館の教室は削除できません。使わない場合は無効にしてください。");
        if(Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM lessons WHERE classroom_id=?) OR EXISTS(SELECT 1 FROM timetables WHERE classroom_id=?)",Boolean.class,id,id)))
            throw ApiException.conflict("CLASSROOM_IN_USE","この教室を使う授業または時間割があるため削除できません。使わなくなった場合は無効にしてください。");
        jdbc.update("DELETE FROM seats WHERE classroom_id=?",id);
        jdbc.update("DELETE FROM classrooms WHERE classroom_id=?",id);
    }
    public Map<String,Object> fromClass(CurrentUser u,Map<String,Object> body){
        admin(u);Input.fields(body,"courseId","classId","validFrom","validUntil","reason");
        lockSchedule();
        long course=Input.id(body.get("courseId")),clazz=Input.id(body.get("classId"));LocalDate from=Input.day(Input.text(body,"validFrom",20,true));String untilText=Input.text(body,"validUntil",20,false);LocalDate until=untilText==null?null:Input.day(untilText);String reason=Input.text(body,"reason",2000,true);
        if(until!=null&&!from.isBefore(until))throw ApiException.bad("対象期間を確認してください。");
        Rows.one(jdbc,"SELECT course_id FROM courses WHERE course_id=? FOR UPDATE",course);
        List<Map<String,Object>> members=Rows.query(jdbc,"SELECT * FROM class_memberships WHERE class_id=? AND valid_from<COALESCE(?::date,'infinity'::date) AND COALESCE(valid_until,'infinity'::date)>?",clazz,until,from);int added=0,skipped=0;
        for(Map<String,Object> m:members){long student=number(m,"studentId");if(jdbc.queryForObject("SELECT count(*) FROM course_students WHERE course_id=? AND student_id=?",Integer.class,course,student)>0){skipped++;continue;}
            LocalDate f=from.isAfter(day(m,"validFrom"))?from:day(m,"validFrom"),end=day(m,"validUntil");if(until!=null&&(end==null||until.isBefore(end)))end=until;
            Map<String,Object> row=new LinkedHashMap<>();row.put("courseId",Long.toString(course));row.put("studentId",Long.toString(student));row.put("validFrom",f.toString());row.put("validUntil",end==null?null:end.toString());row.put("assignmentSource","CLASS");row.put("reason",reason);save(u,"course-students",null,row);added++;
        }return Map.of("added",added,"skipped",skipped);
    }
}
