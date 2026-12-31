package com.harsh.AppointDoctor.Controllers;

import com.harsh.AppointDoctor.DTOs.ApiResponse;
import com.harsh.AppointDoctor.Services.Attendance;
import java.util.UUID;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/appointment/doctor/attendance")
@RequiredArgsConstructor
public class AttendanceController {
    private final Attendance attendance;

    @GetMapping
    public ResponseEntity<?> list(Authentication actor,@RequestParam(required=false) LocalDate from,
        @RequestParam(required=false) LocalDate to,@RequestParam(defaultValue="MISSED") Attendance.Filter filter,
        @RequestParam(defaultValue="0") int page){
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(
            ApiResponse.success(attendance.report(actor,from,to,filter,page),"Attendance",200));
    }
    @PostMapping("/{id}/mark")
    public ApiResponse<?> mark(Authentication actor,@PathVariable UUID id,@RequestBody Attendance.Change change){
        attendance.change(actor,id,change,false);
        return ApiResponse.success(null,"Missed visit recorded",200);
    }
    @PostMapping("/{id}/correct")
    public ApiResponse<?> correct(Authentication actor,@PathVariable UUID id,@RequestBody Attendance.Change change){
        attendance.change(actor,id,change,true);
        return ApiResponse.success(null,"Attendance corrected",200);
    }
}
