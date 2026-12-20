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
    public ApiResponse<Void> professional(Principal actor, @Valid @RequestBody Professional body) {
        service.professional(actor.getName(), body);
        return ApiResponse.success(null, "Professional information saved", 200);
    }

    @PutMapping("/updateEducation")
    public ApiResponse<Void> education(Principal actor, @Valid @RequestBody Education body) {
        service.education(actor.getName(), body);
        return ApiResponse.success(null, "Education saved", 200);
    }

    @PutMapping("/updateClinicInfo")
    public ApiResponse<Void> clinic(Principal actor, @Valid @RequestBody Clinic body) {
        service.clinic(actor.getName(), body);
        return ApiResponse.success(null, "Clinic saved", 200);
    }
}
