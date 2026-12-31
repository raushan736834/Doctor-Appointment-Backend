package com.harsh.AppointDoctor.Controllers;

import com.harsh.AppointDoctor.DTOs.ApiResponse;
import com.harsh.AppointDoctor.Services.DoctorWorkspace;
import java.time.LocalDate;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/appointment/doctor/workspace")
@RequiredArgsConstructor
public class DoctorWorkspaceController {
    private final DoctorWorkspace desk;

    @GetMapping
    public ApiResponse<?> overview(Authentication actor, @RequestParam(required=false) LocalDate date,
            @RequestParam(defaultValue="7") int days) {
        return ApiResponse.success(desk.overview(actor,date,days),"Schedule",200);
    }

    public record Search(String q,int page,boolean signedOnly) {}

    // Keep patient names out of browser history and access-log URLs.
    @PostMapping("/patients")
    public ApiResponse<?> patients(Authentication actor,@RequestBody Search search) {
        return ApiResponse.success(desk.patients(actor,search.q()==null?"":search.q(),search.page(),search.signedOnly()),"Visits",200);
    }

    @GetMapping("/reviews")
    public ApiResponse<?> reviews(Authentication actor,@RequestParam(defaultValue="0") int page) {
        return ApiResponse.success(desk.reviews(actor,page),"Reviews",200);
    }

    @PostMapping("/queue/control/{control}")
    public ApiResponse<?> control(Authentication actor,@PathVariable DoctorWorkspace.Control control,
            @RequestBody DoctorWorkspace.Command command){
        var called=desk.control(actor,control,command);
        if(called!=null)return ApiResponse.success(java.util.Map.of("appointmentId",called),"Patient called",200);
        return ApiResponse.success(control,"Queue updated",200);
    }

    @PostMapping("/{id}/{action}")
    public ApiResponse<?> progress(Authentication actor,@PathVariable UUID id,
            @PathVariable DoctorWorkspace.Action action,@RequestBody DoctorWorkspace.Transition expected) {
        desk.progress(actor,id,action,expected);
        return ApiResponse.success(action,"Visit updated",200);
    }
}
