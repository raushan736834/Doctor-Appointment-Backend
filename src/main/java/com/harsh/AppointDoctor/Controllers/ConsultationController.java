package com.harsh.AppointDoctor.Controllers;

import com.harsh.AppointDoctor.DTOs.ApiResponse;
import com.harsh.AppointDoctor.Services.Consultations;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController @RequiredArgsConstructor
public class ConsultationController {
    private static final String ROOT="/appointment/doctor/consultations/{id}";
    private final Consultations service;
    private ResponseEntity<?> result(Object value){
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.success(value,"OK",200));
    }
    @GetMapping(ROOT)
    public ResponseEntity<?> open(@PathVariable UUID id,Authentication actor){
        return result(service.open(id,actor));
    }
    @ExceptionHandler(Consultations.VisitConflict.class)
    public ResponseEntity<?> visitConflict(Consultations.VisitConflict conflict){
        return ResponseEntity.status(409).cacheControl(CacheControl.noStore())
            .body(java.util.Map.of("code",conflict.getMessage()));
    }
    @PostMapping(ROOT+"/prepare")
    public ResponseEntity<?> prepare(@PathVariable UUID id,Authentication actor){
        return result(service.prepare(id,actor));
    }
    @PutMapping(ROOT+"/draft")
    public ResponseEntity<?> draft(@PathVariable UUID id,Authentication actor,@RequestBody Consultations.Edit edit){
        return result(service.save(id,actor,edit,false));
    }
    @PostMapping(ROOT+"/sign")
    public ResponseEntity<?> sign(@PathVariable UUID id,Authentication actor,@RequestBody Consultations.Edit edit){
        return result(service.save(id,actor,edit,true));
    }
    @GetMapping("/appointment/user/appointments/{id}/instructions")
    public ResponseEntity<?> instructions(@PathVariable UUID id,Authentication actor){
        return result(service.instructions(id,actor));
    }
}
