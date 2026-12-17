package com.attenda.backend.attendance;

import com.attenda.backend.auth.AuthService;
import com.attenda.backend.common.ApiException;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;

@RestController
public class RegisterExport {
    private final ReportingService reports;
    private final AuthService auth;
    static final String[] COLUMNS = {"授業日","時限","授業コード","科目","学籍番号","氏名","出席区分","遅刻","早退","初回登録（日本時間）","退出（日本時間）","確定状況","授業ID"};
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.of("Asia/Tokyo"));

    public RegisterExport(ReportingService reports, AuthService auth) {
        this.reports = reports;
        this.auth = auth;
    }

    @GetMapping("/api/teacher/attendances/export")
    @Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
    @SuppressWarnings("unchecked")
    public ResponseEntity<byte[]> export(Authentication principal, @RequestParam String format,
            @RequestParam(required=false) Long courseId, @RequestParam(required=false) LocalDate from,
            @RequestParam(required=false) LocalDate until, @RequestParam(required=false) Long studentId) throws IOException {
        var user = auth.current(principal);
        if (!Set.of("csv","xlsx").contains(format)) throw ApiException.bad("形式を確認してください。");
        if ("xlsx".equals(format)) {
            var records=reports.registerRows(user,null,courseId,from,until,studentId);
            return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=attenda.xlsx")
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .body(RegisterWorkbook.create(records,false,reports,from,until));
        }
        List<String[]> rows = new ArrayList<>();
        rows.add(COLUMNS);
        int page = 1;
        while (true) {
            var data = reports.history(user,false,courseId,studentId,from,until,page++,200);
            long total = ((Number)data.get("total")).longValue();
            if (total > 30000) throw ApiException.bad("3万件以内になるように科目・期間を絞り込んでください。");
            for (var item : (List<Map<String,Object>>)data.get("items")) rows.add(values(item));
            if (rows.size()-1 >= total) break;
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
            .header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=attenda.csv")
            .contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
            .body(csv(rows));
    }

    private static String date(Object value) {
        return value == null ? "" : DATE.format(OffsetDateTime.parse(value.toString()));
    }

    @GetMapping("/api/teacher/attendances/register")
    public ResponseEntity<byte[]> register(Authentication principal,
            @RequestParam(required=false) Long lessonId, @RequestParam(required=false) Long courseId,
            @RequestParam(required=false) LocalDate from, @RequestParam(required=false) LocalDate until) throws IOException {
        if ((lessonId == null) == (courseId == null)) throw ApiException.bad("授業または科目を指定してください。");
        var rows = reports.registerRows(auth.current(principal), lessonId, courseId, from, until, null);
        var first = rows.getFirst();
        String range = lessonId == null ? first.get("lessonDate")+"_"+rows.getLast().get("lessonDate")
            : first.get("lessonDate")+"_"+RegisterWorkbook.period(first);
        String name = "出席簿_"+first.get("subjectName")+"_"+first.get("courseCode")+"_"+range+".xlsx";
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
            .header("X-Register-Name", java.net.URLEncoder.encode(name, StandardCharsets.UTF_8))
            .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
            .body(RegisterWorkbook.create(rows, lessonId != null, reports, from, until));
    }

    static String status(Map<String,Object> r) {
        boolean cancelled = "CANCELLED".equals(r.get("executionStatus"));
        return cancelled ? "休講" : switch (Objects.toString(r.get("statusCode"),"")) {
            case "PRESENT" -> "出席";
            case "ABSENT" -> "欠課";
            case "SPECIAL_ABSENCE" -> "特別欠席";
            case "APPROVED_ABSENCE" -> "公認欠席";
            case "PENDING" -> r.get("registeredAt") == null ? "未登録" : "教員確認中";
            default -> "未開始";
        };
    }

    static String[] values(Map<String,Object> r) {
        boolean cancelled = "CANCELLED".equals(r.get("executionStatus"));
        String status = status(r);
        return new String[]{r.get("lessonDate").toString(),Objects.toString(r.get("periodNo"),"臨時"),
            (String)r.get("courseCode"),(String)r.get("subjectName"),(String)r.get("studentNo"),
            (String)r.get("displayName"),status,Boolean.TRUE.equals(r.get("isLate"))?"あり":"",
            Boolean.TRUE.equals(r.get("isEarlyLeave"))?"あり":"",date(r.get("registeredAt")),date(r.get("leftAt")),
            cancelled ? "対象外" : "FINALIZED".equals(r.get("attendanceState")) ? "確定済み" : "未確定",r.get("lessonId").toString()};
    }

    static byte[] csv(List<String[]> rows) {
        StringBuilder text = new StringBuilder("\uFEFF");
        for (String[] row : rows) {
            var line = new StringJoiner(",");
            for (String value : row) {
                String safe = value.stripLeading();
                if (!safe.isEmpty() && "=+-@＝＋－＠".indexOf(safe.charAt(0)) >= 0) value = "'" + value;
                line.add("\"" + value.replace("\"", "\"\"") + "\"");
            }
            text.append(line).append("\r\n");
        }
        return text.toString().getBytes(StandardCharsets.UTF_8);
    }
}
