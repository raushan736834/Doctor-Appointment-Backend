package com.harsh.AppointDoctor.Controllers;

import com.harsh.AppointDoctor.DTOs.ApiResponse;
import com.harsh.AppointDoctor.Services.DoctorCalendar;
import java.time.LocalDate;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/appointment/doctor/calendar")
@RequiredArgsConstructor
public class DoctorCalendarController {
    private final DoctorCalendar calendar;

    @GetMapping
    public ApiResponse<?> read(Authentication actor,@RequestParam(required=false) LocalDate start,@RequestParam int days){
        return ApiResponse.success(calendar.range(actor,start,days),"Calendar",200);
    }

    @GetMapping("/{id}")
    public ApiResponse<?> details(Authentication actor,@PathVariable UUID id){
        return ApiResponse.success(calendar.details(actor,id),"Visit",200);
    }

    @PostMapping("/{id}/{action}")
    public ApiResponse<?> change(Authentication actor,@PathVariable UUID id,@PathVariable String action,
                                 @RequestBody DoctorCalendar.Change body){
        return ApiResponse.success(calendar.update(actor,id,action,body),"Appointment updated",200);
    }
}
