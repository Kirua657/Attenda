package com.attenda.backend.attendance;

import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SummaryTests {
    private final OffsetDateTime now=OffsetDateTime.parse("2026-12-02T09:00:00+09:00");
    private Map<String,Object> course(){return new HashMap<>(Map.of("plannedTotalPeriods",30,"requiredNumerator",2,"requiredDenominator",3,"lateConversionCount",3,"earlyConversionCount",3));}
    private Map<String,Object> target(){return new HashMap<>(Map.of("validFrom",LocalDate.parse("2026-01-01")));}
    private List<Map<String,Object>> lessons(int finalized,int absent,int late,int early){List<Map<String,Object>> out=new ArrayList<>();
        for(int i=0;i<30;i++){
            Map<String,Object> l=new HashMap<>();OffsetDateTime start=now.plusDays(i-finalized);
            l.put("lessonId",i+1);l.put("isMakeup",false);l.put("lessonDate",start.toLocalDate());l.put("startsAt",start);l.put("endsAt",start.plusHours(1));
            l.put("executionStatus",i<finalized?"HELD":"PLANNED");l.put("attendanceState",i<finalized?"FINALIZED":"NOT_STARTED");l.put("statusCode",i<absent?"ABSENT":"PRESENT");
            l.put("isLate",i>=absent&&i<absent+late);l.put("isEarlyLeave",i>=absent&&i<absent+early);
            if (Boolean.TRUE.equals(l.get("isEarlyLeave"))) l.put("leftAt",start.plusMinutes(30));
            l.put("planTreatment","COUNT");out.add(l);
        }return out;
    }
    @Test void lectureAndPracticalCountEachLateOrEarlyPeriodOnce(){
        var c=course();var ls=lessons(15,2,5,4);var r=ReportingService.calculate(c,target(),ls,now,true);
        assertEquals(5,r.get("lateEquivalentCount"));assertEquals(3,r.get("convertedAbsentCount"));assertEquals(2,r.get("lateRemainder"));
        assertEquals(7,r.get("absenceBudget"));assertEquals(7,r.get("remainingFullAbsences"));assertEquals(15,r.get("remainingTargetPeriods"));
        assertEquals(100.0*12/15,(Double)r.get("currentRate"),1e-8);
        c.put("requiredNumerator",4);c.put("requiredDenominator",5);
        assertEquals(3,ReportingService.calculate(c,target(),ls,now,true).get("remainingFullAbsences"));
    }
    @Test void combinedLatePeriodsConvertAndEarlyAbsenceDoesNotConvertAgain(){
        var ls=lessons(15,0,2,0);
        for (int i : new int[]{1,2,3}) {
            var row=ls.get(i);row.put("isEarlyLeave",true);
            row.put("leftAt",((OffsetDateTime)row.get("startsAt")).plusMinutes(30).minusSeconds(i==1?1:0));
        }
        ls.get(4).put("statusCode","SPECIAL_ABSENCE");
        var r=ReportingService.calculate(course(),target(),ls,now,true);
        assertEquals(1,r.get("earlyLeaveAbsenceCount"));assertEquals(1,r.get("rawAbsentCount"));
        assertEquals(3,r.get("lateEquivalentCount"));assertEquals(0,r.get("lateRemainder"));assertEquals(2,r.get("convertedAbsentCount"));
        assertEquals(14,r.get("effectivePeriods"));assertEquals(29,r.get("plannedEffectivePeriods"));
    }
    @Test void remainingLessonsLimitFullAbsences(){var r=ReportingService.calculate(course(),target(),lessons(29,0,0,0),now,true);assertEquals(10,r.get("absenceBudget"));assertEquals(1,r.get("remainingFullAbsences"));}
    @Test void zeroDenominatorIsNullAndUnadoptedRulesNeverFinalizeEligibility(){var r=ReportingService.calculate(course(),target(),lessons(0,0,0,0),now,false);assertNull(r.get("currentRate"));assertNull(r.get("absenceBudget"));assertNull(r.get("remainingFullAbsences"));assertEquals("NOT_FINALIZED",r.get("eligibility"));}
    @Test void missingScheduleAndUndecidedCancellationBlockForecast(){var ls=lessons(15,0,0,0);ls.remove(29);assertEquals("PLAN_INCOMPLETE",ReportingService.calculate(course(),target(),ls,now,true).get("forecastState"));ls=lessons(15,0,0,0);ls.get(20).put("executionStatus","CANCELLED");ls.get(20).put("planTreatment","UNDECIDED");assertEquals("PLAN_UNDECIDED",ReportingService.calculate(course(),target(),ls,now,true).get("forecastState"));}
    @Test void removeAndOneToOneMakeupRecalculatePlan(){var ls=lessons(15,0,0,0);ls.get(20).put("executionStatus","CANCELLED");ls.get(20).put("planTreatment","REMOVE");assertEquals(29,ReportingService.calculate(course(),target(),ls,now,true).get("plannedEffectivePeriods"));ls.get(20).put("planTreatment","REPLACE");assertEquals("MAKEUP_UNRESOLVED",ReportingService.calculate(course(),target(),ls,now,true).get("forecastState"));var make=new HashMap<>(ls.get(29));make.put("lessonId",31);make.put("isMakeup",true);make.put("makeupForLessonId",21);ls.add(make);assertEquals(30,ReportingService.calculate(course(),target(),ls,now,true).get("plannedEffectivePeriods"));}
    @Test void pendingPastAndTargetPeriodAreConservative(){var ls=lessons(15,0,0,0);ls.get(0).put("attendanceState","CLOSED");assertEquals("PAST_NOT_FINALIZED",ReportingService.calculate(course(),target(),ls,now,true).get("forecastState"));var t=target();t.put("validFrom",now.toLocalDate());var r=ReportingService.calculate(course(),t,lessons(15,0,0,0),now,true);assertEquals(15,r.get("plannedEffectivePeriods"));assertNull(r.get("currentRate"));}
    @Test void approvedExclusionAdjustsEffectiveAndPlannedPeriods(){var ls=lessons(15,0,0,0);ls.get(0).put("statusCode","APPROVED_ABSENCE");var r=ReportingService.calculate(course(),target(),ls,now,false);assertEquals(14,r.get("effectivePeriods"));assertEquals(29,r.get("plannedEffectivePeriods"));assertEquals("PROJECT_RULES",r.get("calculationState"));assertEquals("FORECAST_DISABLED",r.get("forecastState"));assertNull(r.get("remainingFullAbsences"));}
    @Test void exactRequiredRatioIsNotRoundedIntoFailure(){var r=ReportingService.calculate(course(),target(),lessons(30,10,0,0),now,true);assertEquals(false,r.get("belowRequiredRate"));assertEquals(0,r.get("remainingTargetPeriods"));assertEquals(0,r.get("remainingFullAbsences"));}
}
