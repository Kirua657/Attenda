package com.attenda.backend.attendance;

import com.attenda.backend.auth.CurrentUser;
import com.attenda.backend.common.*;
import java.time.*;
import java.util.*;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Service
@Transactional(readOnly=true)
public class ReportingService {
    private final JdbcTemplate jdbc;private final Clock clock;private final Environment env;
    public ReportingService(JdbcTemplate jdbc,Clock clock,Environment env){this.jdbc=jdbc;this.clock=clock;this.env=env;}
    private long student(CurrentUser u){if(!"STUDENT".equals(u.role())||u.studentId()==null)throw ApiException.forbidden();return u.student();}
    private void teacher(CurrentUser u){if(!u.admin()&&(!"TEACHER".equals(u.role())||u.teacherId()==null))throw ApiException.forbidden();}
    private static long n(Map<String,Object> r,String k){return Long.parseLong(r.get(k).toString());}
    private static LocalDate day(Map<String,Object> r,String k){return r.get(k)==null?null:LocalDate.parse(r.get(k).toString());}
    private static OffsetDateTime time(Map<String,Object> r,String k){return r.get(k)==null?null:OffsetDateTime.parse(r.get(k).toString());}
    /** 遅刻・遅刻扱いの早退は1点（0.1）、欠課は3点（0.3）。9点（0.9）ごとに欠席1日。 */
    static final int LATE_POINTS=1,ABSENT_POINTS=3,POINTS_PER_DAY=9;
    /**
     * 担任向けの出席日数。対象は確定済み（FINALIZED）で休講でない授業。
     * 欠課（30分未満の早退を含む）は0.3、遅刻と遅刻扱いの早退はそれぞれ0.1、公欠・特別欠席は0。
     * 合計が0.9に達するごとに欠席1日（端数は渡された期間＝学期の中だけで数える）。
     * 授業日数＝確定済みの授業があった日数、出席日数＝授業日数−欠席日数。
     */
    static Map<String,Object> dayCount(List<Map<String,Object>> lessons){
        int points=0,absent=0,late=0,early=0,approved=0,present=0,pending=0;Set<String> days=new TreeSet<>();
        for(Map<String,Object> l:lessons){
            if("CANCELLED".equals(l.get("executionStatus")))continue;
            if(!"FINALIZED".equals(l.get("attendanceState"))||l.get("statusCode")==null||"PENDING".equals(l.get("statusCode"))){
                if(!"NOT_STARTED".equals(l.get("attendanceState")))pending++;
                continue;
            }
            days.add(String.valueOf(l.get("lessonDate")));
            String status=attendanceStatus(l);
            switch(status){
                case "ABSENT"->{absent++;points+=ABSENT_POINTS;}
                case "PRESENT"->{
                    present++;
                    if(Boolean.TRUE.equals(l.get("isLate"))){late++;points+=LATE_POINTS;}
                    if(Boolean.TRUE.equals(l.get("isEarlyLeave"))){early++;points+=LATE_POINTS;}
                }
                default->approved++; // 公認欠席・特別欠席は欠席に数えない
            }
        }
        int absenceDays=points/POINTS_PER_DAY;
        Map<String,Object> r=new LinkedHashMap<>();
        r.put("lessonDays",days.size());r.put("absenceDays",absenceDays);r.put("attendanceDays",Math.max(0,days.size()-absenceDays));
        r.put("points",points);r.put("remainderPoints",points%POINTS_PER_DAY);
        r.put("countedPeriods",present+absent+approved);r.put("presentPeriods",present);r.put("absentPeriods",absent);
        r.put("lateCount",late);r.put("earlyLeaveCount",early);r.put("approvedAbsencePeriods",approved);r.put("pendingPeriods",pending);
        return r;
    }
    static String attendanceStatus(Map<String,Object> row) {
        OffsetDateTime start = time(row, "attendanceBaseAt");
        if (start == null) start = time(row, "startsAt");
        return EarlyDeparture.status((String) row.get("statusCode"), Boolean.TRUE.equals(row.get("isEarlyLeave")),
            time(row, "leftAt"), EarlyDeparture.boundary(start, time(row, "endsAt")));
    }
    private Map<String,Object> course(CurrentUser u,long id,Long student){
        Map<String,Object> c=Rows.one(jdbc,"SELECT c.*,s.subject_name,t.term_name,t.starts_on,t.ends_on,cl.class_name FROM courses c JOIN subjects s ON s.subject_id=c.subject_id JOIN academic_terms t ON t.term_id=c.term_id JOIN classes cl ON cl.class_id=c.class_id WHERE course_id=?",id);
        if(student!=null){if(jdbc.queryForObject("SELECT count(*) FROM course_students WHERE course_id=? AND student_id=?",Integer.class,id,student)==0)throw ApiException.forbidden();}
        else {teacher(u);if(!u.admin()&&n(c,"teacherId")!=Long.parseLong(u.teacherId()))throw ApiException.forbidden();}
        return c;
    }
    public Object courses(CurrentUser u,boolean own){
        List<Map<String,Object>> items;
        if(own){long student=student(u);items=Rows.query(jdbc,"""
            SELECT c.course_id,c.course_code,c.planned_total_periods,c.required_numerator,c.required_denominator,c.is_active,
              s.subject_name,t.term_name,t.academic_year,t.starts_on term_start,t.ends_on term_end,cl.class_name,u.display_name teacher_name,cs.valid_from,cs.valid_until
            FROM courses c JOIN course_students cs ON cs.course_id=c.course_id JOIN subjects s ON s.subject_id=c.subject_id
            JOIN academic_terms t ON t.term_id=c.term_id JOIN classes cl ON cl.class_id=c.class_id JOIN teachers te ON te.teacher_id=c.teacher_id JOIN users u ON u.user_id=te.user_id
            WHERE cs.student_id=? ORDER BY t.starts_on DESC,c.course_code
            """,student);
        }else{teacher(u);items=Rows.query(jdbc,"""
            SELECT c.course_id,c.course_code,c.is_active,s.subject_name,t.term_name,t.academic_year,t.starts_on term_start,t.ends_on term_end,cl.class_name
            FROM courses c JOIN subjects s ON s.subject_id=c.subject_id JOIN academic_terms t ON t.term_id=c.term_id JOIN classes cl ON cl.class_id=c.class_id
            """+(u.admin()?"":" WHERE c.teacher_id=?")+" ORDER BY t.starts_on DESC,c.course_code",u.admin()?new Object[]{}:new Object[]{Long.parseLong(u.teacherId())});}
        return Map.of("items",items);
    }
    public Object historyStudents(CurrentUser user) {
        teacher(user);
        return Map.of("items", Rows.query(jdbc, """
            SELECT DISTINCT s.student_id,s.student_no,u.display_name
            FROM lessons l JOIN course_students cs ON cs.course_id=l.course_id
                AND cs.valid_from<=l.lesson_date AND (cs.valid_until IS NULL OR l.lesson_date<cs.valid_until)
            JOIN students s USING(student_id) JOIN users u USING(user_id)
            """ + (user.admin() ? "" : " WHERE l.teacher_id=?") + " ORDER BY s.student_no",
            user.admin() ? new Object[]{} : new Object[]{Long.parseLong(user.teacherId())}));
    }

    public Object lessonHistory(CurrentUser user, Long courseId, LocalDate from, LocalDate until, int page) {
        teacher(user);
        if (page<1 || (from!=null && until!=null && from.isAfter(until)))
            throw ApiException.bad("検索期間とページを確認してください。");
        var args = new ArrayList<Object>();
        String where = " WHERE true";
        if (!user.admin()) { where+=" AND l.teacher_id=?"; args.add(Long.parseLong(user.teacherId())); }
        if (courseId!=null) { course(user,courseId,null); where+=" AND l.course_id=?"; args.add(courseId); }
        if (from!=null) { where+=" AND l.lesson_date>=?"; args.add(from); }
        if (until!=null) { where+=" AND l.lesson_date<=?"; args.add(until); }
        int size=20;
        Long total=jdbc.queryForObject("SELECT count(*) FROM lessons l"+where,Long.class,args.toArray());
        args.add(size);
        args.add((page-1L)*size);
        // Page lessons before joining students so that a class cannot straddle pages.
        var rows=Rows.query(jdbc, """
            WITH selected AS (SELECT l.* FROM lessons l
            """ + where + """
                ORDER BY l.lesson_date DESC,l.starts_at DESC,l.lesson_id DESC LIMIT ? OFFSET ?)
            SELECT l.lesson_id,l.lesson_date,l.period_no,l.starts_at,l.ends_at,l.attendance_base_at,
                   l.execution_status,l.attendance_state,sub.subject_name,cl.class_name,
                   cs.student_id,a.status_code,a.is_late,a.is_early_leave,a.left_at
            FROM selected l JOIN courses c ON c.course_id=l.course_id
            JOIN subjects sub ON sub.subject_id=c.subject_id JOIN classes cl ON cl.class_id=c.class_id
            LEFT JOIN course_students cs ON cs.course_id=l.course_id AND cs.valid_from<=l.lesson_date
              AND (cs.valid_until IS NULL OR l.lesson_date<cs.valid_until)
            LEFT JOIN attendances a ON a.lesson_id=l.lesson_id AND a.student_id=cs.student_id
            ORDER BY l.lesson_date DESC,l.starts_at DESC,l.lesson_id DESC
            """,args.toArray());
        var items=new LinkedHashMap<Object,Map<String,Object>>();
        for (var row:rows) {
            var item=items.computeIfAbsent(row.get("lessonId"),id -> {
                var result=new LinkedHashMap<String,Object>();
                for (String key:List.of("lessonId","lessonDate","periodNo","startsAt","subjectName",
                        "className","executionStatus","attendanceState")) result.put(key,row.get(key));
                for (String key:List.of("present","late","absent","excused","pending")) result.put(key,0);
                return result;
            });
            if(row.get("studentId")==null || "CANCELLED".equals(row.get("executionStatus"))) continue;
            String key=switch(Objects.toString(attendanceStatus(row),"")) {
                case "PRESENT" -> Boolean.TRUE.equals(row.get("isLate")) ? "late" : "present";
                case "ABSENT" -> "absent";
                case "APPROVED_ABSENCE","SPECIAL_ABSENCE" -> "excused";
                default -> "pending";
            };
            item.put(key,(int)item.get(key)+1);
        }
        return Map.of("items",items.values(),"total",total,"page",page,"pageSize",size);
    }

    public Object rosterForCourse(CurrentUser u,long courseId){course(u,courseId,null);return Map.of("items",Rows.query(jdbc,"SELECT s.student_id,s.student_no,u.display_name FROM course_students cs JOIN students s ON s.student_id=cs.student_id JOIN users u ON u.user_id=s.user_id WHERE cs.course_id=? ORDER BY s.student_no",courseId));}
    List<Map<String,Object>> registerRows(CurrentUser user, Long lessonId, Long courseId,
                                          LocalDate from, LocalDate until, Long studentId) {
        teacher(user);
        if (from != null && until != null && from.isAfter(until))
            throw ApiException.bad("授業と検索期間を確認してください。");
        var args = new ArrayList<Object>();
        String filter;
        if (lessonId != null) {
            filter = "l.lesson_id=?";
            args.add(lessonId);
        } else {
            filter = "true";
            if (courseId != null) {
                course(user, courseId, null);
                filter += " AND l.course_id=?";
                args.add(courseId);
            }
            if (studentId != null) { filter += " AND s.student_id=?"; args.add(studentId); }
            if (from != null) { filter += " AND l.lesson_date>=?"; args.add(from); }
            if (until != null) { filter += " AND l.lesson_date<=?"; args.add(until); }
        }
        if (!user.admin()) { filter += " AND l.teacher_id=?"; args.add(Long.parseLong(user.teacherId())); }
        var rows = Rows.query(jdbc, """
            SELECT l.course_id,l.lesson_id,l.lesson_date,l.period_no,l.starts_at,l.ends_at,l.attendance_base_at,
                   l.execution_status,l.attendance_state,l.is_makeup,l.makeup_for_lesson_id,l.plan_treatment,
                   c.course_code,c.planned_total_periods,c.required_numerator,c.required_denominator,
                   c.late_conversion_count,sub.subject_name,s.student_id,s.student_no,u.display_name,
                   cm.class_name,cm.attendance_no,cs.valid_from,cs.valid_until,
                   a.status_code,a.is_late,a.is_early_leave,a.registered_at,a.left_at
            FROM lessons l JOIN courses c ON c.course_id=l.course_id JOIN subjects sub ON sub.subject_id=c.subject_id
            JOIN course_students cs ON cs.course_id=l.course_id AND cs.valid_from<=l.lesson_date
              AND (cs.valid_until IS NULL OR l.lesson_date<cs.valid_until)
            JOIN students s ON s.student_id=cs.student_id JOIN users u ON u.user_id=s.user_id
            LEFT JOIN attendances a ON a.lesson_id=l.lesson_id AND a.student_id=s.student_id
            LEFT JOIN LATERAL (
                SELECT cl.class_name,m.attendance_no FROM class_memberships m JOIN classes cl ON cl.class_id=m.class_id
                WHERE m.student_id=s.student_id AND m.valid_from<=l.lesson_date
                  AND (m.valid_until IS NULL OR l.lesson_date<m.valid_until)
                ORDER BY m.valid_from DESC,m.membership_id DESC LIMIT 1
            ) cm ON true
            WHERE
            """ + filter + " ORDER BY l.lesson_date,l.starts_at,l.lesson_id,s.student_no LIMIT 30001", args.toArray());
        if (rows.isEmpty()) throw ApiException.missing();
        if (rows.size()>30000) throw ApiException.bad("3万件以内になるように期間を絞り込んでください。");
        rows.forEach(row -> row.put("statusCode", attendanceStatus(row)));
        return rows;
    }

    Map<String,Object> registerTotals(List<Map<String,Object>> studentRows) {
        var first = studentRows.getFirst();
        return calculate(first, first, studentRows, OffsetDateTime.now(clock), false);
    }

    public Map<String,Object> history(CurrentUser u,boolean own,Long courseId,Long studentId,LocalDate from,LocalDate until,int page,int pageSize){
        if(own)studentId=student(u);else teacher(u);
        if(from!=null&&until!=null&&from.isAfter(until))throw ApiException.bad("検索期間を確認してください。");
        if(page<1||pageSize<1||pageSize>200)throw ApiException.bad("ページと表示件数を確認してください。");
        List<Object> args=new ArrayList<>();String where=" WHERE true";
        if(own){where+=" AND cs.student_id=?";args.add(studentId);}else if(!u.admin()){where+=" AND l.teacher_id=?";args.add(Long.parseLong(u.teacherId()));}
        if(courseId!=null){if(own)course(u,courseId,studentId);else course(u,courseId,null);where+=" AND l.course_id=?";args.add(courseId);}
        if(studentId!=null&&!own){where+=" AND cs.student_id=?";args.add(studentId);}
        if(from!=null){where+=" AND l.lesson_date>=?";args.add(from);}if(until!=null){where+=" AND l.lesson_date<=?";args.add(until);}
        String base="""
            FROM lessons l JOIN courses c ON c.course_id=l.course_id JOIN subjects sub ON sub.subject_id=c.subject_id
            JOIN course_students cs ON cs.course_id=l.course_id AND cs.valid_from<=l.lesson_date AND (cs.valid_until IS NULL OR l.lesson_date<cs.valid_until)
            JOIN students s ON s.student_id=cs.student_id JOIN users u ON u.user_id=s.user_id
            LEFT JOIN attendances a ON a.lesson_id=l.lesson_id AND a.student_id=s.student_id
            """;
        long total=jdbc.queryForObject("SELECT count(*) "+base+where,Long.class,args.toArray());args.add(pageSize);args.add(((long)page-1)*pageSize);
        String projection="SELECT l.lesson_id,l.course_id,l.lesson_date,l.period_no,l.starts_at,l.ends_at,l.attendance_base_at,l.attendance_state,l.execution_status,c.course_code,sub.subject_name,a.attendance_id,a.status_code,COALESCE(a.is_late,false) is_late,COALESCE(a.is_early_leave,false) is_early_leave,a.registered_at,a.left_at,a.remarks,a.version"+(own?"":",s.student_id,s.student_no,u.display_name");
        if (own) {
            projection += ",last_request.state request_state,last_request.response request_response,last_request.reason request_reason,last_request.request_kind";
            base += """
                LEFT JOIN LATERAL (
                    SELECT state,response,reason,request_kind FROM correction_requests
                    WHERE attendance_id=a.attendance_id ORDER BY request_id DESC LIMIT 1
                ) last_request ON true
                """;
        }
        var items = Rows.query(jdbc,projection+" "+base+where+" ORDER BY l.lesson_date DESC,l.starts_at DESC,l.lesson_id DESC,s.student_no,s.student_id LIMIT ? OFFSET ?",args.toArray());
        for (var item : items) {
            item.put("statusCode", attendanceStatus(item));
            item.remove("attendanceBaseAt");
        }
        return Map.of("items",items,"total",total,"page",page,"pageSize",pageSize);
    }
    public Object audit(CurrentUser u,long attendanceId){
        teacher(u);Map<String,Object> l=Rows.one(jdbc,"SELECT l.teacher_id FROM attendances a JOIN lessons l ON l.lesson_id=a.lesson_id WHERE attendance_id=?",attendanceId);
        if(!u.admin()&&n(l,"teacherId")!=Long.parseLong(u.teacherId()))throw ApiException.forbidden();
        List<Map<String,Object>> rows=Rows.query(jdbc,"SELECT h.history_id,h.reason,h.changed_at,u.display_name changed_by_name,h.before_values::text before_values,h.after_values::text after_values FROM attendance_histories h JOIN users u ON u.user_id=h.changed_by_user_id WHERE attendance_id=? ORDER BY changed_at,history_id",attendanceId);
        JsonMapper mapper=new JsonMapper();for(Map<String,Object> r:rows){r.put("beforeValues",mapper.readTree(r.get("beforeValues").toString()));r.put("afterValues",mapper.readTree(r.get("afterValues").toString()));}
        return Map.of("items",rows);
    }
    public Map<String,Object> summary(CurrentUser u,long courseId,Long studentId){
        boolean own="STUDENT".equals(u.role());if(own)studentId=student(u);else if(studentId==null)throw ApiException.bad("学生を指定してください。");
        Map<String,Object> c=course(u,courseId,own?studentId:null);
        Map<String,Object> target=Rows.one(jdbc,"SELECT cs.*,s.student_no,u.display_name FROM course_students cs JOIN students s ON s.student_id=cs.student_id JOIN users u ON u.user_id=s.user_id WHERE cs.course_id=? AND cs.student_id=?",courseId,studentId);
        List<Map<String,Object>> all=Rows.query(jdbc,"SELECT l.*,a.status_code,a.left_at,COALESCE(a.is_late,false) is_late,COALESCE(a.is_early_leave,false) is_early_leave FROM lessons l LEFT JOIN attendances a ON a.lesson_id=l.lesson_id AND a.student_id=? WHERE l.course_id=? ORDER BY l.starts_at",studentId,courseId);
        boolean forecastEnabled=env.getProperty("ATTENDA_DEVELOPMENT_FORECAST",Boolean.class,true);
        Map<String,Object> result=calculate(c,target,all,OffsetDateTime.now(clock),forecastEnabled);result.put("courseId",Long.toString(courseId));result.put("subjectName",c.get("subjectName"));result.put("termName",c.get("termName"));result.put("studentNo",target.get("studentNo"));result.put("displayName",target.get("displayName"));return result;
    }
    /** 出席不足にならずに休める残り時限数（上限−換算欠課）。この値以下＝あと2回以内の欠課で不足、を「要注意」とする（0未満はすでに不足）。 */
    static final int ALERT_MARGIN=1;
    /**
     * 要注意の学生（あと2回以内の欠課で出席不足になる、またはすでに不足）。
     * 管理者は全授業、教員は担当授業、学生は自分の履修授業が対象。有効な授業編成と、今日時点で履修中の学生だけを見る。
     * 過去の授業に未確定が残っていても、確定済みの記録で計算する（見込みの状態は forecastState で返す）。
     */
    public Map<String,Object> alerts(CurrentUser u){
        boolean own="STUDENT".equals(u.role());Long self=own?student(u):null;if(!own)teacher(u);
        LocalDate today=LocalDate.now(clock.withZone(ZoneId.of("Asia/Tokyo")));
        String filter=own?" AND EXISTS(SELECT 1 FROM course_students x WHERE x.course_id=c.course_id AND x.student_id=?)":u.admin()?"":" AND c.teacher_id=?";
        Object[] args=own?new Object[]{self}:u.admin()?new Object[]{}:new Object[]{Long.parseLong(u.teacherId())};
        List<Map<String,Object>> courses=Rows.query(jdbc,"SELECT c.*,s.subject_name,t.term_name,t.starts_on,t.ends_on,cl.class_name FROM courses c JOIN subjects s ON s.subject_id=c.subject_id JOIN academic_terms t ON t.term_id=c.term_id JOIN classes cl ON cl.class_id=c.class_id WHERE c.is_active"+filter+" ORDER BY c.course_code",args);
        boolean forecastEnabled=env.getProperty("ATTENDA_DEVELOPMENT_FORECAST",Boolean.class,true);OffsetDateTime now=OffsetDateTime.now(clock);
        List<Map<String,Object>> items=new ArrayList<>();
        for(Map<String,Object> c:courses){
            long course=n(c,"courseId");
            List<Map<String,Object>> targets=Rows.query(jdbc,"""
                SELECT cs.*,s.student_no,u.display_name FROM course_students cs JOIN students s ON s.student_id=cs.student_id
                JOIN users u ON u.user_id=s.user_id WHERE cs.course_id=? AND cs.valid_from<=? AND (cs.valid_until IS NULL OR ?<cs.valid_until)
                """+(own?" AND cs.student_id=?":"")+" ORDER BY s.student_no",own?new Object[]{course,today,today,self}:new Object[]{course,today,today});
            if(targets.isEmpty())continue;
            List<Map<String,Object>> lessons=Rows.query(jdbc,"SELECT l.* FROM lessons l WHERE l.course_id=? ORDER BY l.starts_at",course);
            Map<String,Map<String,Object>> marks=new HashMap<>();
            for(Map<String,Object> a:Rows.query(jdbc,"SELECT a.lesson_id,a.student_id,a.status_code,a.left_at,a.is_late,a.is_early_leave FROM attendances a JOIN lessons l ON l.lesson_id=a.lesson_id WHERE l.course_id=?"+(own?" AND a.student_id=?":""),own?new Object[]{course,self}:new Object[]{course}))
                marks.put(a.get("lessonId")+":"+a.get("studentId"),a);
            for(Map<String,Object> target:targets){
                List<Map<String,Object>> all=new ArrayList<>();
                for(Map<String,Object> l:lessons){
                    Map<String,Object> row=new HashMap<>(l);Map<String,Object> a=marks.get(l.get("lessonId")+":"+target.get("studentId"));
                    row.put("statusCode",a==null?null:a.get("statusCode"));row.put("leftAt",a==null?null:a.get("leftAt"));
                    row.put("isLate",a!=null&&Boolean.TRUE.equals(a.get("isLate")));row.put("isEarlyLeave",a!=null&&Boolean.TRUE.equals(a.get("isEarlyLeave")));
                    all.add(row);
                }
                Map<String,Object> r=calculate(c,target,all,now,forecastEnabled);
                if(r.get("absenceLimit")==null)continue; // 予定時限数が未確定の授業は判定しない
                int margin=((Number)r.get("absenceLimit")).intValue()-((Number)r.get("convertedAbsentCount")).intValue();
                if(margin>ALERT_MARGIN)continue;
                Map<String,Object> item=new LinkedHashMap<>();
                item.put("courseId",Long.toString(course));item.put("courseCode",c.get("courseCode"));item.put("subjectName",c.get("subjectName"));item.put("className",c.get("className"));
                item.put("studentId",target.get("studentId"));item.put("studentNo",target.get("studentNo"));item.put("displayName",target.get("displayName"));
                item.put("absenceLimit",r.get("absenceLimit"));item.put("convertedAbsentCount",r.get("convertedAbsentCount"));item.put("remainingAbsences",margin);
                item.put("shortage",margin<0);item.put("currentRate",r.get("currentRate"));item.put("forecastState",r.get("forecastState"));
                items.add(item);
            }
        }
        items.sort(Comparator.comparingInt((Map<String,Object> x)->(Integer)x.get("remainingAbsences")).thenComparing(x->String.valueOf(x.get("studentNo"))));
        return Map.of("items",items,"margin",ALERT_MARGIN);
    }
    static Map<String,Object> calculate(Map<String,Object> c,Map<String,Object> target,List<Map<String,Object>> all,OffsetDateTime now,boolean forecastEnabled){
        int planned=(int)n(c,"plannedTotalPeriods"),num=(int)n(c,"requiredNumerator"),den=(int)n(c,"requiredDenominator");
        int interval=(int)n(c,"lateConversionCount");
        int finalized=0,approved=0,special=0,present=0,absent=0,late=0,early=0,lateEquivalent=0,earlyAbsences=0,p=0,base=0;
        boolean undecided=false,makeupUnresolved=false,pastPending=false,targetUnconfirmed=false;
        LocalDate from=day(target,"validFrom"),until=day(target,"validUntil");
        Map<Long,List<Map<String,Object>>> replacements=new HashMap<>();
        for(Map<String,Object> l:all){if(Boolean.TRUE.equals(l.get("isMakeup"))&&l.get("makeupForLessonId")!=null)replacements.computeIfAbsent(n(l,"makeupForLessonId"),x->new ArrayList<>()).add(l);else base++;}
        for(Map<String,Object> l:all){LocalDate date=day(l,"lessonDate");boolean eligible=!date.isBefore(from)&&(until==null||date.isBefore(until));
            if("CANCELLED".equals(l.get("executionStatus"))){
                if(eligible){if("UNDECIDED".equals(l.get("planTreatment"))||"COUNT".equals(l.get("planTreatment")))undecided=true;
                    if("REPLACE".equals(l.get("planTreatment"))){List<Map<String,Object>> match=replacements.getOrDefault(n(l,"lessonId"),List.of());if(match.size()!=1||"CANCELLED".equals(match.get(0).get("executionStatus")))makeupUnresolved=true;else{LocalDate d=day(match.get(0),"lessonDate");if(d.isBefore(from)||(until!=null&&!d.isBefore(until)))targetUnconfirmed=true;}}}
                continue;
            }
            if(!eligible)continue;p++;
            if(!time(l,"endsAt").isAfter(now)&&!"FINALIZED".equals(l.get("attendanceState")))pastPending=true;
            if(!"HELD".equals(l.get("executionStatus"))||!"FINALIZED".equals(l.get("attendanceState")))continue;
            finalized++;
            String status=Objects.toString(attendanceStatus(l),"PENDING");
            boolean lateArrival=Boolean.TRUE.equals(l.get("isLate"));
            boolean earlyDeparture=Boolean.TRUE.equals(l.get("isEarlyLeave"));
            boolean hasExitTime=l.get("leftAt")!=null;
            if ("PRESENT".equals(status) || "ABSENT".equals(status)) {
                if (lateArrival) late++;
                if (earlyDeparture) early++;
            }
            switch(status){
                case "APPROVED_ABSENCE" -> approved++;
                case "SPECIAL_ABSENCE" -> special++;
                case "ABSENT" -> { absent++; if (earlyDeparture) earlyAbsences++; }
                case "PRESENT" -> {
                    present++;
                    if (lateArrival || (earlyDeparture && hasExitTime)) lateEquivalent++;
                    if (earlyDeparture && !hasExitTime) targetUnconfirmed=true;
                }
                default -> targetUnconfirmed=true;
            }
        }
        int effective=finalized-approved-special,converted=absent+lateEquivalent/interval;int finalP=Math.max(0,p-approved-special);
        String state=planned==0||base!=planned?"PLAN_INCOMPLETE":undecided?"PLAN_UNDECIDED":makeupUnresolved?"MAKEUP_UNRESOLVED":targetUnconfirmed?"TARGET_UNCONFIRMED":pastPending?"PAST_NOT_FINALIZED":!forecastEnabled?"FORECAST_DISABLED":"READY";
        boolean planKnown=!Set.of("PLAN_INCOMPLETE","PLAN_UNDECIDED","MAKEUP_UNRESOLVED","TARGET_UNCONFIRMED").contains(state);Integer P=planKnown?finalP:null;Integer R=P==null?null:Math.max(0,P-effective);
        Integer required=P==null?null:(int)(((long)P*num+den-1)/den),limit=P==null?null:P-required;boolean ready=state.equals("READY");
        Map<String,Object> r=new LinkedHashMap<>();r.put("plannedTotalPeriods",planned);r.put("finalizedPeriods",finalized);r.put("effectivePeriods",effective);r.put("finalizedEffectivePeriods",effective);r.put("plannedEffectivePeriods",P);r.put("presentCount",present);r.put("approvedAbsenceCount",approved);r.put("specialAbsenceCount",special);r.put("rawAbsentCount",absent);r.put("lateCount",late);r.put("earlyLeaveCount",early);r.put("lateEquivalentCount",lateEquivalent);r.put("lateRemainder",lateEquivalent%interval);r.put("earlyLeaveRemainder",0);r.put("earlyLeaveAbsenceCount",earlyAbsences);r.put("convertedAbsentCount",converted);r.put("requiredNumerator",num);r.put("requiredDenominator",den);r.put("requiredAttendancePeriods",required);r.put("absenceLimit",limit);r.put("currentRate",effective==0?null:100.0*Math.max(0,effective-converted)/effective);r.put("absenceBudget",ready?limit-converted:null);r.put("remainingTargetPeriods",R);r.put("remainingFullAbsences",ready?Math.min(R,Math.max(0,limit-converted)):null);r.put("forecastState",state);r.put("calculationState","PROJECT_RULES");r.put("eligibility","NOT_FINALIZED");
        r.put("belowRequiredRate",effective>0&&(long)Math.max(0,effective-converted)*den<(long)effective*num);
        r.put("forecastAssumptions",List.of(
            "設定された出席基準に基づく参考値です。最終受験資格は未確定です。",
            "公認欠席・特別欠席は本人の有効時限数から除きます。",
            "授業の基準時刻から30分未満の早退は欠課、30分以降は遅刻扱いです。",
            "通常の遅刻と遅刻扱いの早退は同じ時限で1回まで数え、" + interval + "回で欠課1時限に換算します。",
            "見込みは今後の授業が予定どおり実施され、追加の遅刻・早退や除外がない場合です。"));return r;
    }
}
