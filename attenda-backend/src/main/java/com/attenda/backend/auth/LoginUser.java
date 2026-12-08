package com.attenda.backend.auth;

import java.util.List;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;

public final class LoginUser extends User {
    public final long version;

    public LoginUser(String login, String hash, boolean enabled, String role, long version) {
        super(login, hash, enabled, true, true, true, List.of(new SimpleGrantedAuthority("ROLE_" + role)));
        this.version = version;
    }
}
