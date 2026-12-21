package com.harsh.AppointDoctor.Controllers;
import com.harsh.AppointDoctor.DTOs.ApiResponse;
import com.harsh.AppointDoctor.Services.DoctorSettingsService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.security.Principal;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController @RequiredArgsConstructor
public class CredentialReviewController {
    private final DoctorSettingsService service;
    public record Decision(@NotNull Boolean approve,@Size(max=255) String reason){}
    @GetMapping("/admin/credential-reviews")
    public ApiResponse<?> pending(@RequestParam(defaultValue="0") int page){
        return ApiResponse.success(service.pending(page),"Pending changes",200);
    }
    @GetMapping("/api/doctors/credential-reviews")
    public ApiResponse<?> mine(Principal actor){
        return ApiResponse.success(service.mine(actor.getName()),"Recent changes",200);
    }
    @PutMapping("/admin/credential-reviews/{id}")
    public ApiResponse<?> decide(@PathVariable String id,Principal actor,@Valid @RequestBody Decision decision){
        service.decide(id,actor.getName(),decision.approve(),decision.reason());
        return ApiResponse.success(null,"Review recorded",200);
    }
}
