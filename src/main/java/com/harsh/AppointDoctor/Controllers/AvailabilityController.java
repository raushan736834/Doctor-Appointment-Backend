package com.harsh.AppointDoctor.Controllers;

import com.harsh.AppointDoctor.DTOs.ApiResponse;
import com.harsh.AppointDoctor.Services.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import lombok.RequiredArgsConstructor;
import java.util.UUID;

@RestController
@RequestMapping("/appointment/doctor/availability")
@RequiredArgsConstructor
public class AvailabilityController {
    private final ClinicSchedule schedule;
    private final DoctorAppointmentService doctors;
    @GetMapping public ApiResponse<?> read(Authentication actor){
        return ApiResponse.success(schedule.view(doctors.extractDoctorId(actor)),"Availability",200);
    }
    @PostMapping("/week") public ApiResponse<?> week(Authentication actor,@RequestBody ClinicSchedule.Week week){
        schedule.week(doctors.extractDoctorId(actor),week);
        return read(actor);
    }
    @PostMapping("/rules") public ApiResponse<?> add(Authentication actor,@RequestBody ClinicSchedule.Rule rule){
        schedule.add(doctors.extractDoctorId(actor),rule);
        return read(actor);
    }
    @PostMapping("/remove/{key}") public ApiResponse<?> remove(Authentication actor,@PathVariable UUID key){
        schedule.remove(doctors.extractDoctorId(actor),key);
        return read(actor);
    }
}
