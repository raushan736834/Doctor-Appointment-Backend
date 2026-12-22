package com.harsh.AppointDoctor.Controllers;
import com.harsh.AppointDoctor.DTOs.DoctorPrivateProfileDTO;

import com.harsh.AppointDoctor.DTOs.ApiResponse;
import com.harsh.AppointDoctor.Models.DoctorProfile;
import com.harsh.AppointDoctor.Services.DoctorProfileService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;


@RestController
@RequestMapping("/api/doctor")
@RequiredArgsConstructor
public class SpecialistController {

    private final DoctorProfileService doctorService;

    @GetMapping("/{email}")
    public ResponseEntity<ApiResponse<DoctorPrivateProfileDTO.Legacy>> fetchDoctorProfile(@PathVariable String email) {

        com.harsh.AppointDoctor.Utility.CurrentPatient.requireOwner(email);
        DoctorProfile doctors = doctorService.getDoctorData(email);
        if (doctors == null) {
            return new ResponseEntity<>(HttpStatus.NOT_FOUND);
        }
        return new ResponseEntity<>(ApiResponse.success(DoctorPrivateProfileDTO.legacy(doctors),"",200), HttpStatus.OK);
    }


}
