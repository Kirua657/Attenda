package com.attenda.backend.attendance;

import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** 担任向けの出席日数：遅刻0.1・欠課0.3、0.9ごとに欠席1日（学期の中で数える）。 */
class HomeroomDayCountTests {
    private static Map<String,Object> lesson(String date,int hour,String status,boolean late,boolean early,Integer leftAfterMinutes){
        Map<String,Object> l=new HashMap<>();OffsetDateTime start=OffsetDateTime.parse(date+"T"+String.format("%02d",hour)+":00:00+09:00");
        l.put("lessonDate",LocalDate.parse(date));l.put("startsAt",start);l.put("endsAt",start.plusMinutes(90));
        l.put("executionStatus","HELD");l.put("attendanceState","FINALIZED");l.put("statusCode",status);
        l.put("isLate",late);l.put("isEarlyLeave",early);
        if(leftAfterMinutes!=null)l.put("leftAt",start.plusMinutes(leftAfterMinutes));
        return l;
    }
    private static Map<String,Object> present(String date,int hour){return lesson(date,hour,"PRESENT",false,false,null);}
    private static Map<String,Object> absent(String date,int hour){return lesson(date,hour,"ABSENT",false,false,null);}

    @Test void threeAbsencesMakeOneDayAndTheRemainderIsKept(){
        var ls=List.of(absent("2026-12-01",9),absent("2026-12-01",11),present("2026-12-02",9),absent("2026-12-03",9),
            lesson("2026-12-03",11,"PRESENT",true,false,null));
        var r=ReportingService.dayCount(ls);
        assertEquals(3,r.get("lessonDays"));
        assertEquals(10,r.get("points"));       // 0.3×3 + 0.1
        assertEquals(1,r.get("absenceDays"));   // 0.9 で1日
        assertEquals(1,r.get("remainderPoints"));
        assertEquals(2,r.get("attendanceDays"));
        assertEquals(3,r.get("absentPeriods"));assertEquals(1,r.get("lateCount"));
    }

    @Test void nineLatesAreOneDayAndApprovedAbsenceIsZero(){
        List<Map<String,Object>> ls=new ArrayList<>();
        for(int d=1;d<=9;d++)ls.add(lesson(String.format("2026-11-%02d",d),9,"PRESENT",true,false,null));
        ls.add(lesson("2026-11-10",9,"APPROVED_ABSENCE",false,false,null));
        var r=ReportingService.dayCount(ls);
        assertEquals(9,r.get("points"));assertEquals(1,r.get("absenceDays"));assertEquals(0,r.get("remainderPoints"));
        assertEquals(10,r.get("lessonDays"));assertEquals(9,r.get("attendanceDays"));assertEquals(1,r.get("approvedAbsencePeriods"));
    }

    @Test void earlyLeaveFollowsTheThirtyMinuteRule(){
        var shortStay=lesson("2026-12-01",9,"PRESENT",false,true,20);  // 30分未満の早退は欠課（0.3）
        var longStay=lesson("2026-12-01",11,"PRESENT",true,true,60);   // 遅刻0.1＋遅刻扱いの早退0.1
        var r=ReportingService.dayCount(List.of(shortStay,longStay));
        assertEquals(5,r.get("points"));assertEquals(1,r.get("absentPeriods"));
        assertEquals(1,r.get("lateCount"));assertEquals(1,r.get("earlyLeaveCount"));
    }

    @Test void cancelledAndUnfinalizedLessonsAreNotCounted(){
        var cancelled=absent("2026-12-01",9);cancelled.put("executionStatus","CANCELLED");
        var open=absent("2026-12-02",9);open.put("attendanceState","CLOSED");
        var future=lesson("2026-12-20",9,null,false,false,null);future.put("attendanceState","NOT_STARTED");
        var r=ReportingService.dayCount(List.of(cancelled,open,future,present("2026-12-03",9)));
        assertEquals(1,r.get("lessonDays"));assertEquals(0,r.get("points"));assertEquals(1,r.get("pendingPeriods"));
    }
}
