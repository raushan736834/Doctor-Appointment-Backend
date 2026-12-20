package com.harsh.AppointDoctor.Controllers;

import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import java.util.Map;

@RestController
public class IdentityController {
    @GetMapping("/api/v1/auth/me")
    public Map<String, String> identity(Authentication authentication) {
        return Map.of("email", authentication.getName());
    }
}
