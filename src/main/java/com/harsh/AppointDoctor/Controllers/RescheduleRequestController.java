package com.harsh.AppointDoctor.Controllers;

import com.harsh.AppointDoctor.DTOs.ApiResponse;
import com.harsh.AppointDoctor.Services.*;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/appointment/user/reschedule-requests")
@RequiredArgsConstructor
public class RescheduleRequestController {
    private final RescheduleRequests requests;
    private final CommonAppointmentService changes;
    @GetMapping
    public ResponseEntity<?> pending(Authentication patient){
        return ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore())
            .body(ApiResponse.success(requests.pending(patient.getName()),"Proposed changes",200));
    }
    public enum Choice { ACCEPT, DECLINE }
    @PostMapping("/{booking}/{id}/{choice}")
    public ApiResponse<?> reply(Authentication patient,@PathVariable UUID booking,@PathVariable UUID id,@PathVariable Choice choice){
        changes.reply(booking,id.toString(),patient.getName(),choice==Choice.ACCEPT);
        return ApiResponse.success(choice,"Decision recorded",200);
    }
}
