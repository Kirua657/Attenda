package com.attenda.backend.auth;

public record CurrentUser(String userId, String displayName, String role, String studentId, String teacherId, boolean passwordChangeRequired) {
    public long id() { return Long.parseLong(userId); }
    public long student() { return Long.parseLong(studentId); }
    public boolean admin() { return "ADMIN".equals(role); }
}
