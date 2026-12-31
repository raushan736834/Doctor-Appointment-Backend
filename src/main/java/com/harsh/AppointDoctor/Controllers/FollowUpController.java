package com.harsh.AppointDoctor.Controllers;

import com.harsh.AppointDoctor.DTOs.ApiResponse;
import com.harsh.AppointDoctor.Services.FollowUps;
import java.time.LocalDate;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
public class FollowUpController {
    private static final String DOCTOR = "/appointment/doctor/consultations/{id}/follow-up";
    private static final String PATIENT = "/appointment/user/appointments/{id}/follow-up";
    private final FollowUps service;

    private ResponseEntity<?> result(Object data) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.success(data, "OK", 200));
    }

    @GetMapping(DOCTOR)
    public ResponseEntity<?> doctor(@PathVariable UUID id, Authentication actor) {
        return result(service.get(id, actor, true));
    }

    @PutMapping(DOCTOR)
    public ResponseEntity<?> recommend(@PathVariable UUID id, Authentication actor,
                                       @RequestBody FollowUps.Recommendation input) {
        return result(service.recommend(id, actor, input));
    }

    @GetMapping(PATIENT)
    public ResponseEntity<?> patient(@PathVariable UUID id, Authentication actor) {
        return result(service.get(id, actor, false));
    }

    @GetMapping(PATIENT + "/slots")
    public ResponseEntity<?> slots(@PathVariable UUID id, Authentication actor, @RequestParam LocalDate day) {
        return result(service.options(id, actor, day));
    }

    @PostMapping(PATIENT + "/confirm")
    public ResponseEntity<?> confirm(@PathVariable UUID id, Authentication actor,
                                     @RequestBody FollowUps.Confirmation input) {
        return result(service.confirm(id, actor, input));
    }
}
