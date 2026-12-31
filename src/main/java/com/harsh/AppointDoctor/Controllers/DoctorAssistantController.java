package com.harsh.AppointDoctor.Controllers;

import com.harsh.AppointDoctor.Services.DoctorAssistant;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
public class DoctorAssistantController {
    private final DoctorAssistant assistant;

    @PostMapping("/appointment/doctor/assistant")
    public ResponseEntity<?> ask(Authentication actor, @RequestBody DoctorAssistant.Request request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(assistant.run(actor, request));
    }
}
