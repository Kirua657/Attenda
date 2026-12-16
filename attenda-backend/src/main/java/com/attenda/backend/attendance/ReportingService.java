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
    private static String attendanceStatus(Map<String,Object> row) {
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
            SELECT c.course_id,c.course_code,c.is_active,s.subject_name,t.term_name,t.academic_year,cl.class_name
            FROM courses c JOIN subjects s ON s.subject_id=c.subject_id JOIN academic_terms t ON t.term_id=c.term_id JOIN classes cl ON cl.class_id=c.class_id
            """+(u.admin()?"":" WHERE c.teacher_id=?")+" ORDER BY t.starts_on DESC,c.course_code",u.admin()?new Object[]{}:new Object[]{Long.parseLong(u.teacherId())});}
        return Map.of("items",items);
    }
    public Object rosterForCourse(CurrentUser u,long courseId){course(u,courseId,null);return Map.of("items",Rows.query(jdbc,"SELECT s.student_id,s.student_no,u.display_name FROM course_students cs JOIN students s ON s.student_id=cs.student_id JOIN users u ON u.user_id=s.user_id WHERE cs.course_id=? ORDER BY s.student_no",courseId));}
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
