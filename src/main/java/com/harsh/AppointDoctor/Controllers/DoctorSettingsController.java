package com.harsh.AppointDoctor.Controllers;

import com.harsh.AppointDoctor.DTOs.ApiResponse;
import com.harsh.AppointDoctor.DTOs.DoctorDTOs.ProfileEdits.*;
import com.harsh.AppointDoctor.Services.DoctorSettingsService;
import jakarta.validation.Valid;
import java.security.Principal;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/doctors")
@RequiredArgsConstructor
public class DoctorSettingsController {
    private final DoctorSettingsService service;

    @PutMapping("/updatePersonalInfo")
    public ApiResponse<Void> personal(Principal actor, @Valid @RequestBody Personal body) {
        service.personal(actor.getName(), body);
        return ApiResponse.success(null, "Personal information saved", 200);
    }

    @PutMapping("/updateProfessionalInfo")
    public ApiResponse<?> professional(Principal actor, @Valid @RequestBody Professional body) {
        boolean staged=service.professional(actor.getName(),body);
        return ApiResponse.success(java.util.Map.of("pendingReview",staged),
            staged?"Credentials submitted for review. Approved details remain visible.":"Changes saved",200);
    }

    @PutMapping("/updateEducation")
    public ApiResponse<?> education(Principal actor, @Valid @RequestBody Education body) {
        boolean staged=service.education(actor.getName(),body);
        return ApiResponse.success(java.util.Map.of("pendingReview",staged),
            staged?"Credentials submitted for review. Approved details remain visible.":"Changes saved",200);
    }

    @PutMapping("/updateClinicInfo")
    public ApiResponse<Void> clinic(Principal actor, @Valid @RequestBody Clinic body) {
        service.clinic(actor.getName(), body);
        return ApiResponse.success(null, "Clinic saved", 200);
    }
}
