package com.attenda.backend.admin;

import com.attenda.backend.auth.AuthService;
import com.attenda.backend.common.ApiException;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.*;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
public class BulkImportController {
    private final AuthService auth;
    private final ManagementService management;
    private final JdbcTemplate jdbc;

    public BulkImportController(AuthService auth, ManagementService management, JdbcTemplate jdbc) {
        this.auth = auth;
        this.management = management;
        this.jdbc = jdbc;
    }

    @PostMapping("/api/admin/{resource}/import")
    @Transactional
    public Map<String,Object> create(Authentication principal, @PathVariable String resource,
                                      @RequestBody List<List<String>> rows) {
        var user = auth.current(principal);
        management.admin(user);
        int columns = switch (resource) {
            case "students" -> 4;
            case "teachers" -> 4;
            case "lessons" -> 7;
            default -> throw ApiException.missing();
        };
        if (rows.isEmpty() || rows.size() > 100) throw ApiException.bad("一度に1〜100件を指定してください。");
        // 学生は初期パスワードを自動で作るので、登録結果として学籍番号・ログインIDと一緒に1回だけ返す。
        List<Map<String,Object>> accounts = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) {
            String prefix = "データ" + (i + 1) + "件目：";
            var row = rows.get(i);
            if (row == null || row.size() != columns || row.stream().anyMatch(v -> v == null || v.isBlank() || v.length() > 100))
                throw ApiException.bad(prefix + "列数、空欄、文字数を確認してください。");
            try {
                var data = resource.equals("lessons") ? lesson(row) : account(resource, row);
                var saved = management.save(user, resource, null, data);
                if (saved.containsKey("initialPassword")) {
                    Map<String,Object> account = new LinkedHashMap<>();
                    account.put("studentNo", saved.get("studentNo"));
                    account.put("displayName", saved.get("displayName"));
                    account.put("loginId", saved.get("loginId"));
                    account.put("initialPassword", saved.get("initialPassword"));
                    accounts.add(account);
                }
            } catch (DataIntegrityViolationException e) {
                throw ApiException.conflict("IMPORT_CONFLICT", prefix + "番号・ログインIDまたは授業の開始日時が重複しています。");
            } catch (ApiException e) {
                throw new ApiException(e.status, e.code, prefix + e.getMessage());
            } catch (DateTimeParseException e) {
                throw ApiException.bad(prefix + "時刻は09:15の形式で指定してください。");
            }
        }
        return accounts.isEmpty() ? Map.of("added", rows.size()) : Map.of("added", rows.size(), "accounts", accounts);
    }

    private Map<String,Object> account(String resource, List<String> row) {
        Map<String,Object> data = new HashMap<>();
        boolean student = resource.equals("students");
        data.put(student ? "studentNo" : "teacherCode", row.get(0));
        data.put("displayName", row.get(1));
        data.put("loginId", row.get(2));
        // 学生：学籍番号,氏名,ログインID,在籍状態（初期パスワードは自動）／教員：教員コード,氏名,ログインID,初期パスワード
        if (student) {
            if (!Set.of("ENROLLED","LEAVE","WITHDRAWN","GRADUATED").contains(row.get(3)))
                throw ApiException.bad("在籍状態が不正です。");
            data.put("studentState", row.get(3));
            data.put("isActive", "ENROLLED".equals(row.get(3)));
        } else {
            data.put("password", row.get(3));
            data.put("isActive", true);
        }
        return data;
    }

    private Map<String,Object> lesson(List<String> row) {
        var course = jdbc.queryForList("SELECT course_id FROM courses WHERE course_code=? AND is_active", Long.class, row.get(0));
        var teacher = jdbc.queryForList("""
            SELECT teacher_id FROM teachers t JOIN users u ON u.user_id=t.user_id
            WHERE teacher_code=? AND t.is_active AND u.is_active
            """, Long.class, row.get(1));
        if (course.isEmpty() || teacher.isEmpty()) throw ApiException.bad("有効な開講授業コードと教員コードを指定してください。");
        Map<String,Object> data = new HashMap<>();
        data.put("courseId",course.getFirst().toString());
        data.put("teacherId",teacher.getFirst().toString());
        data.put("lessonDate",row.get(2));
        data.put("periodNo",row.get(3));
        data.put("startsAt",row.get(2)+"T"+LocalTime.parse(row.get(4))+"+09:00");
        data.put("endsAt",row.get(2)+"T"+LocalTime.parse(row.get(5))+"+09:00");
        data.put("deliveryMode",row.get(6));
        data.put("executionStatus","PLANNED");
        data.put("isMakeup",false);
        data.put("planTreatment","COUNT");
        return data;
    }
}
