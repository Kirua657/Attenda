package com.attenda.backend.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.web.filter.OncePerRequestFilter;

/** 単一サーバー用の短時間の試行制限。成功時はカウンターを解除する。 */
final class LoginThrottle extends OncePerRequestFilter {
    private static final int LIMIT = 5;
    private static final int MAX_KEYS = 10000;
    private static final long WINDOW_MS = 60000;
    private record Key(String address, String login, boolean passwordAction) {}
    private record Window(long start, int count) {}
    private final Map<Key, Window> attempts = new LinkedHashMap<>();
    private final Clock clock;

    LoginThrottle(Clock clock) { this.clock = clock; }

    private synchronized long reserve(Key key) {
        long now = clock.millis();
        Window window = attempts.get(key);
        if (window == null || now - window.start() >= WINDOW_MS) {
            if (attempts.size() >= MAX_KEYS && window == null) attempts.remove(attempts.keySet().iterator().next());
            attempts.put(key, new Window(now, 1));
            return 0;
        }
        if (window.count() >= LIMIT) return Math.ceilDiv(WINDOW_MS - (now - window.start()), 1000);
        attempts.put(key, new Window(window.start(), window.count() + 1));
        return 0;
    }

    @Override protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws IOException, ServletException {
        String path = req.getServletPath();
        boolean passwordAction = path.equals("/api/auth/password") || path.matches("/api/admin/users/[0-9]+/reset-password");
        if (!"POST".equals(req.getMethod()) || (!"/api/auth/login".equals(path) && !passwordAction)) {
            chain.doFilter(req, res);
            return;
        }
        String login = passwordAction ? "password:" + req.getSession().getId() : req.getParameter("loginId");
        login = login == null ? "" : login.trim();
        Key key = new Key(req.getRemoteAddr(), !passwordAction && login.length() > 50 ? "" : login, passwordAction);
        long wait = reserve(key);
        if (wait > 0) {
            res.setHeader("Retry-After", Long.toString(wait));
            SecurityConfig.json(res, 429, """
                {"code":"LOGIN_THROTTLED","message":"ログインの試行が続いています。%d秒後にもう一度お試しください。","fieldErrors":{}}
                """.formatted(wait));
            return;
        }
        chain.doFilter(req, res);
        if (res.getStatus() == 200) {
            synchronized (this) { attempts.remove(key); }
        }
    }
}
