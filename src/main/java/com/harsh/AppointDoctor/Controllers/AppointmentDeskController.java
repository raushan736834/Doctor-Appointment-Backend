package com.harsh.AppointDoctor.Controllers;

import com.harsh.AppointDoctor.DTOs.ApiResponse;
import com.harsh.AppointDoctor.Services.AppointmentDesk;
import jakarta.validation.Valid;
import java.security.Principal;
import java.time.LocalDate;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/admin/appointments")
@RequiredArgsConstructor
public class AppointmentDeskController {
    private final AppointmentDesk desk;

    @GetMapping("/{id}/details")
    public ApiResponse<?> details(@PathVariable UUID id,Principal user){
        return ApiResponse.success(desk.detail(id,user.getName()),"Appointment",200);
    }

    @GetMapping("/{id}/slots")
    public ApiResponse<?> slots(@PathVariable UUID id,@RequestParam LocalDate date){
        return ApiResponse.success(desk.slots(id,date),"Available times",200);
    }

    @PostMapping("/{id}/change")
    public ApiResponse<?> change(@PathVariable UUID id,@Valid @RequestBody AppointmentDesk.Change body,Principal user){
        desk.change(id,body,user.getName());
        return ApiResponse.success(body.action(),"Appointment updated",200);
    }

    @PostMapping("/emergency")
    public ApiResponse<?> emergency(@Valid @RequestBody AppointmentDesk.Emergency body,Principal user){
        desk.emergency(body,user.getName());
        return ApiResponse.success(body.visits().size(),"Batch accepted",200);
    }
}
