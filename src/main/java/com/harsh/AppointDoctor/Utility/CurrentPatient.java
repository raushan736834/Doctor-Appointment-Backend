package com.harsh.AppointDoctor.Utility;

import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.access.AccessDeniedException;

public final class CurrentPatient {
    private CurrentPatient() {}

    public static void requireOwner(String email) {
        var caller = SecurityContextHolder.getContext().getAuthentication();
        if (caller == null || !caller.isAuthenticated() || !caller.getName().equals(email)) {
            throw new AccessDeniedException("Access denied");
        }
    }
}
