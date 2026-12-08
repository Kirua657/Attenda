package com.attenda.backend.auth;

import com.attenda.backend.common.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
public class PasswordController {
    private final AuthService auth;
    private final JdbcTemplate jdbc;
    private final PasswordEncoder encoder;
    private final SecureRandom random = new SecureRandom();

    public PasswordController(AuthService auth, JdbcTemplate jdbc, PasswordEncoder encoder) {
        this.auth = auth;
        this.jdbc = jdbc;
        this.encoder = encoder;
    }

    private void verify(Authentication principal, CurrentUser user, String password) {
        String hash = jdbc.query("""
            SELECT password_hash FROM users WHERE user_id=? AND credential_version=? FOR UPDATE
            """, (rs,n) -> rs.getString(1), user.id(), ((LoginUser)principal.getPrincipal()).version).stream()
            .findFirst().orElseThrow(() -> ApiException.conflict("SESSION_CHANGED","再ログインしてください。"));
        if (password == null || !encoder.matches(password, hash))
            throw ApiException.bad("現在のパスワードを確認してください。");
    }

    @PostMapping("/api/auth/password")
    @Transactional
    public Map<String,Boolean> change(Authentication principal, @RequestBody Map<String,String> body,
                                      HttpServletRequest request) {
        CurrentUser user = auth.account(principal);
        String current = body.get("currentPassword"), next = body.get("newPassword");
        verify(principal, user, current);
        if (next == null || next.isBlank() || next.length() < 12 || next.getBytes(StandardCharsets.UTF_8).length > 72
                || next.equals(current)) throw ApiException.bad("現在と異なる12文字以上、UTF-8で72バイト以内のパスワードを入力してください。");
        jdbc.update("""
            UPDATE users SET password_hash=?, credential_version=credential_version+1,
                password_change_required=false, temporary_password_until=NULL, updated_at=CURRENT_TIMESTAMP
            WHERE user_id=?
            """, encoder.encode(next), user.id());
        jdbc.update("INSERT INTO password_events(target_id,actor_id,action) VALUES (?,?,'CHANGE')",user.id(),user.id());
        var session = request.getSession(false);
        if (session != null) session.invalidate();
        return Map.of("changed",true);
    }

    @PostMapping("/api/admin/users/{id}/reset-password")
    @Transactional
    public Map<String,String> reset(Authentication principal, @PathVariable long id, @RequestBody Map<String,String> body) {
        CurrentUser admin = auth.current(principal);
        if (!admin.admin()) throw ApiException.forbidden();
        verify(principal, admin, body.get("currentPassword"));
        byte[] bytes = new byte[18];
        random.nextBytes(bytes);
        String temporary = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        int count = jdbc.update("""
            UPDATE users SET password_hash=?,credential_version=credential_version+1,password_change_required=true,
                temporary_password_until=CURRENT_TIMESTAMP+interval '24 hours',updated_at=CURRENT_TIMESTAMP
            WHERE user_id=? AND role IN ('STUDENT','TEACHER') AND is_active AND login_id=?
            """, encoder.encode(temporary),id,body.get("loginId"));
        if (count != 1) throw ApiException.bad("再設定する学生・教員のログインIDと有効状態を確認してください。");
        jdbc.update("INSERT INTO password_events(target_id,actor_id,action) VALUES (?,?,'RESET')",id,admin.id());
        return Map.of("temporaryPassword",temporary);
    }
}
