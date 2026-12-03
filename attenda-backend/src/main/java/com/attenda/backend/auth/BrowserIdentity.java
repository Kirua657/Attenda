package com.attenda.backend.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;

public final class BrowserIdentity {
    public static final String COOKIE = "attenda_browser";

    private BrowserIdentity() {}

    public static String valid(String value) {
        return value != null && value.matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}") ? value : null;
    }

    public static void issueIfMissing(HttpServletRequest request, HttpServletResponse response, boolean secure) {
        if (request.getCookies() != null) {
            for (var cookie : request.getCookies()) {
                if (COOKIE.equals(cookie.getName()) && valid(cookie.getValue()) != null) return;
            }
        }
        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(COOKIE, UUID.randomUUID().toString())
            .httpOnly(true).secure(secure || request.isSecure()).sameSite("Lax").path("/api")
            .maxAge(Duration.ofDays(30)).build().toString());
    }
}
