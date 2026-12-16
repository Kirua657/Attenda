package com.attenda.backend.admin;

import java.util.*;

/** Field definitions are also the API's form contract. No arbitrary tables or SQL are accepted. */
public final class AdminCatalog {
    public record Field(String name,String label,String type,boolean required,int maxLength,Integer min,Integer max,String reference,List<String> choices,Object defaultValue,boolean createOnly) {}
    public record Resource(String name,String label,String table,String id,List<Field> fields) {}
    private static Field text(String n,String l,int max){return new Field(n,l,"text",true,max,null,null,null,List.of(),null,false);}
    private static Field num(String n,String l,int min,int max,int def){return new Field(n,l,"number",true,0,min,max,null,List.of(),def,false);}
    private static Field optionalNum(String n,String l,int min,int max,int def){return new Field(n,l,"number",false,0,min,max,null,List.of(),def,false);}
    private static Field ref(String n,String l,String resource,boolean required){return new Field(n,l,"reference",required,0,null,null,resource,List.of(),null,false);}
    private static Field bool(String n,String l){return new Field(n,l,"checkbox",true,0,null,null,null,List.of(),true,false);}
    private static Field date(String n,String l,boolean required){return new Field(n,l,"date",required,0,null,null,null,List.of(),null,false);}
    private static Field time(String n,String l,String type,boolean required){return new Field(n,l,type,required,0,null,null,null,List.of(),null,false);}
    private static Field choice(String n,String l,String def,String...v){return new Field(n,l,"select",true,30,null,null,null,List.of(v),def,false);}
    private static Field note(String n,String l,int max,boolean required){return new Field(n,l,"textarea",required,max,null,null,null,List.of(),null,false);}
    private static Field create(String n,String l,String type,int max){return new Field(n,l,type,true,max,null,null,null,List.of(),null,true);}
    public static final Map<String,Resource> ALL=new LinkedHashMap<>();
    private static void add(String n,String l,String t,String id,Field...fs){ALL.put(n,new Resource(n,l,t,id,List.of(fs)));}
    static {
        add("students","学生","students","student_id",text("studentNo","学籍番号",20),text("displayName","氏名",50),create("loginId","ログインID","text",50),text("studentState","在籍状態",20),bool("isActive","有効"));
        add("teachers","教員","teachers","teacher_id",text("teacherCode","教員コード",20),text("displayName","氏名",50),create("loginId","ログインID","text",50),create("password","初期パスワード","password",72),bool("isActive","有効"));
        add("classes","クラス","classes","class_id",num("academicYear","年度",2000,2200,2026),text("className","クラス名",20),num("grade","学年",1,10,1),note("departmentName","学科",80,false),note("majorName","専攻",80,false),ref("homeroomTeacherId","担任","teachers",false),bool("isActive","有効"));
        add("calendar-events","行事・休暇","calendar_events","event_id",text("eventName","行事・休暇名",100),ref("classId","対象クラス（空欄は全校）","classes",false),date("startsOn","開始日",true),date("endsOn","最終日",true),bool("noClasses","休業日（一括配置から除く）"));
        add("academic-terms","学期","academic_terms","term_id",num("academicYear","年度",2000,2200,2026),text("termName","学期名",20),date("startsOn","開始日",true),date("endsOn","最終日（この日を含む）",true));
        add("subject-types","科目区分","subject_types","subject_type_id",text("typeName","区分名",20),num("requiredNumerator","必要率の分子",0,32767,2),num("requiredDenominator","必要率の分母",1,32767,3));
        add("subjects","科目","subjects","subject_id",text("subjectCode","科目コード",20),text("subjectName","科目名",100),ref("subjectTypeId","科目区分","subject-types",true),bool("isActive","有効"));
        add("courses","授業編成","courses","course_id",text("courseCode","開講授業コード",30),ref("subjectId","科目","subjects",true),ref("termId","学期","academic-terms",true),ref("classId","クラス","classes",true),ref("teacherId","主担当","teachers",true),num("plannedTotalPeriods","予定総時限数",0,32767,0),num("requiredNumerator","必要率の分子",0,32767,2),num("requiredDenominator","必要率の分母",1,32767,3),num("lateConversionCount","遅刻から欠課1への換算回数",1,32767,3),num("earlyConversionCount","早退から欠課1への換算回数",1,32767,3),bool("isActive","有効"));
        add("periods","時限","periods","period_no",num("periodNo","時限番号",1,30,1),time("startTime","開始時刻","time",true),time("endTime","終了時刻","time",true));
        add("timetables","時間割","timetables","timetable_id",ref("courseId","開講授業","courses",true),num("dayOfWeek","曜日（月1〜日7）",1,7,1),ref("periodNo","時限","periods",true),ref("classroomId","通常教室","classrooms",false),bool("isActive","有効"));
        add("class-memberships","クラス所属","class_memberships","membership_id",ref("studentId","学生","students",true),ref("classId","クラス","classes",true),num("attendanceNo","出席番号",1,32767,1),date("validFrom","開始日（含む）",true),date("validUntil","終了日（含まない・継続は空欄）",false));
        add("course-students","授業対象者","course_students","course_student_id",ref("courseId","開講授業","courses",true),ref("studentId","学生","students",true),date("validFrom","開始日（含む）",true),date("validUntil","終了日（含まない・継続は空欄）",false),choice("assignmentSource","指定元","INDIVIDUAL","CLASS","INDIVIDUAL"),note("reason","追加・期間変更の理由",2000,true));
        add("classrooms","教室","classrooms","classroom_id",text("classroomName","教室名",50),new Field("usesSeats","座席を使う","checkbox",false,0,null,null,null,List.of(),true,false),bool("isActive","有効"));
        add("lessons","実施授業","lessons","lesson_id",ref("courseId","開講授業","courses",true),ref("timetableId","時間割（臨時は空欄）","timetables",false),ref("teacherId","当日の担当","teachers",true),ref("classroomId","当日の教室","classrooms",false),optionalNum("seatLayoutVersion","座席配置版（教室なしは無視）",1,2147483647,1),ref("periodNo","時限","periods",false),date("lessonDate","実施日",true),time("startsAt","予定開始（日本時間）","datetime-local",true),time("endsAt","予定終了（日本時間）","datetime-local",true),choice("deliveryMode","形態","NORMAL","NORMAL","ONLINE"),choice("executionStatus","実施状態","PLANNED","PLANNED","CANCELLED"),new Field("isMakeup","補講","checkbox",true,0,null,null,null,List.of(),false,false),ref("makeupForLessonId","振替元の休講授業","lessons",false),new Field("cancellationScope","休講範囲","select",false,10,null,null,null,List.of("SCHOOL","CLASS","LESSON"),null,false),note("cancellationNote","休講理由",255,false),choice("planTreatment","予定数の取扱い","COUNT","COUNT","REMOVE","REPLACE","UNDECIDED"));
    }
    private AdminCatalog() {}
}
