package com.harsh.AppointDoctor.Controllers;

import com.harsh.AppointDoctor.DTOs.ApiResponse;
import com.harsh.AppointDoctor.Services.AdminSlots;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.time.LocalDate;
import java.util.*;
import static org.springframework.http.HttpStatus.BAD_REQUEST;

@RestController
@RequestMapping("/admin/slots")
@RequiredArgsConstructor
public class SlotGenerationController {
    private final AdminSlots slots;
    private final com.harsh.AppointDoctor.Services.SlotCleanupService cleanup;

    @GetMapping("/cleanup")
    public ApiResponse<?> cleanup(@RequestParam String doctorId,@RequestParam LocalDate date){
        return ApiResponse.success(cleanup.summary(doctorId,date),"Read-only preview",200);
    }

    @GetMapping("/doctors")
    public ApiResponse<?> doctors(@RequestParam(defaultValue="") String q,@RequestParam(defaultValue="0") int page){
        return ApiResponse.success(slots.search(q,page),"",200);
    }

    @GetMapping("/day")
    public ApiResponse<?> day(@RequestParam String doctorId,@RequestParam LocalDate date){
        return ApiResponse.success(slots.day(doctorId,date),"",200);
    }

    @PostMapping("/generate/{doctorId}")
    public ApiResponse<?> generate(Authentication actor,@PathVariable String doctorId,@RequestParam(defaultValue="14") int days){
        return ApiResponse.success(slots.generate(actor.getName(),doctorId,days),"Schedule updated",200);
    }

    public record Bulk(int days,boolean confirmed){}
    @PostMapping("/generate")
    public ApiResponse<?> generateAll(Authentication actor,@RequestBody Bulk input){
        if(!input.confirmed()||input.days()<1||input.days()>30)throw new ResponseStatusException(BAD_REQUEST);
        var ids=slots.eligibleIds();
        var failed=new ArrayList<String>();
        long created=0;
        for(String id:ids){
            // Each doctor's schedule and audit entry commit independently.
            try { created+=slots.generate(actor.getName(),id,input.days()).created(); }
            catch(ResponseStatusException | IllegalArgumentException | java.time.DateTimeException e){failed.add(id);}
        }
        return ApiResponse.success(Map.of("created",created,"updated",ids.size()-failed.size(),"failed",failed),"",200);
    }

    @PostMapping("/change/{doctorId}")
    public ApiResponse<?> change(Authentication actor,@PathVariable String doctorId,@Valid @RequestBody AdminSlots.Change change){
        slots.change(actor.getName(),doctorId,change);
        return ApiResponse.success(null,"Schedule updated",200);
    }
}
