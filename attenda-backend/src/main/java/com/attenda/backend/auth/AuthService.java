package com.attenda.backend.auth;

import com.attenda.backend.common.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

@Service
public class AuthService {
    private final JdbcTemplate jdbc;
    public AuthService(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    public CurrentUser current(Authentication auth) {
        CurrentUser user = account(auth);
        if (user.passwordChangeRequired())
            throw new ApiException(HttpStatus.FORBIDDEN, "PASSWORD_CHANGE_REQUIRED", "仮パスワードを変更してください。");
        return user;
    }
    public CurrentUser account(Authentication auth) {
        if (auth == null || !(auth.getPrincipal() instanceof LoginUser login)) throw new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "ログインしてください。");
        return jdbc.query("""
            SELECT u.user_id, u.display_name, u.role, u.password_change_required, s.student_id, t.teacher_id
            FROM users u LEFT JOIN students s ON s.user_id=u.user_id
            LEFT JOIN teachers t ON t.user_id=u.user_id AND t.is_active=true
            WHERE u.login_id=? AND u.is_active=true AND u.credential_version=?
              AND (u.temporary_password_until IS NULL OR u.temporary_password_until>CURRENT_TIMESTAMP)
            """, (rs,n) -> new CurrentUser(rs.getString("user_id"), rs.getString("display_name"), rs.getString("role"),
                rs.getString("student_id"), rs.getString("teacher_id"),rs.getBoolean("password_change_required")), auth.getName(), login.version).stream().findFirst()
            .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "ACCOUNT_DISABLED", "アカウントを確認してください。"));
    }
}
