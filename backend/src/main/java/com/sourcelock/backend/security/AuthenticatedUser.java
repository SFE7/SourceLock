package com.sourcelock.backend.security;

import java.security.Principal;
import java.util.List;

public record AuthenticatedUser(String username, String role, List<String> groups) implements Principal {
    @Override
    public String getName() {
        return username;
    }
}
