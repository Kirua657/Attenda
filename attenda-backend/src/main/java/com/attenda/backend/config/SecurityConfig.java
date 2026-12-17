package com.attenda.backend.config;

import java.time.Clock;
import java.nio.charset.StandardCharsets;
import jakarta.servlet.http.HttpServletResponse;
import com.attenda.backend.auth.BrowserIdentity;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import com.attenda.backend.auth.LoginUser;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
public class SecurityConfig {
    @Bean Clock clock() { return Clock.systemUTC(); }
    @Bean PasswordEncoder passwordEncoder() {
        BCryptPasswordEncoder delegate = new BCryptPasswordEncoder();
        return new PasswordEncoder() {
            @Override public String encode(CharSequence raw) { return delegate.encode(raw); }
            @Override public boolean matches(CharSequence raw, String encoded) {
                if(raw==null || raw.toString().getBytes(StandardCharsets.UTF_8).length>72) return false;
                return delegate.matches(raw,encoded);
            }
            @Override public boolean upgradeEncoding(String encoded) { return delegate.upgradeEncoding(encoded); }
        };
    }
    @Bean UserDetailsService userDetailsService(JdbcTemplate jdbc) {
        return login -> jdbc.query("SELECT login_id, password_hash, role, is_active, credential_version FROM users WHERE login_id = ? AND (temporary_password_until IS NULL OR temporary_password_until > CURRENT_TIMESTAMP)",
            (rs, n) -> new LoginUser(rs.getString("login_id"), rs.getString("password_hash"),
                rs.getBoolean("is_active"), rs.getString("role"), rs.getLong("credential_version")), login)
            .stream().findFirst().orElseThrow(() -> new UsernameNotFoundException("Account not found"));
    }
    @Bean SecurityFilterChain apiSecurity(HttpSecurity http, Clock clock,
        @Value("${server.servlet.session.cookie.secure:false}") boolean secureCookies) throws Exception {
        // CSRFは既定のセッション保存・マスク付きトークンを使用。無効化しない。
        http.addFilterBefore(new LoginThrottle(clock),
            org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter.class);
        http.authorizeHttpRequests(auth -> auth
            .requestMatchers("/api/health", "/api/auth/csrf", "/api/auth/login").permitAll()
            .requestMatchers("/api/student/**").hasRole("STUDENT")
            .requestMatchers("/api/teacher/lessons/*/open", "/api/teacher/lessons/*/qr/current",
                "/api/teacher/lessons/*/close", "/api/teacher/lessons/*/finalize",
                "/api/teacher/lessons/*/record-past").hasRole("TEACHER")
            .requestMatchers("/api/teacher/**").hasAnyRole("TEACHER", "ADMIN")
            .requestMatchers("/api/admin/**").hasRole("ADMIN")
            .anyRequest().authenticated())
            .requestCache(cache -> cache.disable())
            .formLogin(login -> login.loginProcessingUrl("/api/auth/login").usernameParameter("loginId")
                .successHandler((req, res, auth) -> {
                    if (auth.getAuthorities().stream().anyMatch(role -> "ROLE_STUDENT".equals(role.getAuthority()))) {
                        BrowserIdentity.issueIfMissing(req, res, secureCookies);
                    }
                    json(res, 200, "{\"authenticated\":true}");
                })
                .failureHandler((req, res, e) -> json(res, 401, "{\"code\":\"BAD_CREDENTIALS\",\"message\":\"ログインIDまたはパスワードを確認してください。\",\"fieldErrors\":{}}")))
            .logout(logout -> logout.logoutUrl("/api/auth/logout").deleteCookies("JSESSIONID")
                .logoutSuccessHandler((req, res, auth) -> res.setStatus(204)))
            .exceptionHandling(errors -> errors
                .authenticationEntryPoint((req, res, e) -> json(res, 401, "{\"code\":\"UNAUTHENTICATED\",\"message\":\"ログインしてください。\",\"fieldErrors\":{}}"))
                .accessDeniedHandler((req, res, e) -> json(res, 403, "{\"code\":\"FORBIDDEN_OR_CSRF\",\"message\":\"権限またはセッションを確認し、画面を更新してください。\",\"fieldErrors\":{}}")));
        return http.build();
    }
    static void json(HttpServletResponse res, int status, String text) throws java.io.IOException {
        res.setStatus(status); res.setCharacterEncoding("UTF-8"); res.setContentType("application/json"); res.getWriter().write(text);
    }
}
