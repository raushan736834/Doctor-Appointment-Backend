package com.harsh.AppointDoctor.Controllers;

import com.harsh.AppointDoctor.DTOs.ApiResponse;
import com.harsh.AppointDoctor.Services.*;
import java.time.LocalDate;
import java.util.UUID;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/front-desk")
@RequiredArgsConstructor
public class FrontDeskController {
    private static final String ROOT="/{doctor}/{clinic}";
    private final FrontDesk desk;
    private ResponseEntity<?> ok(Object data){
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.success(data,"OK",200));
    }
    @GetMapping("/clinics")
    public ResponseEntity<?> clinics(Authentication actor){return ok(desk.clinics(actor));}
    @GetMapping("/team")
    public ResponseEntity<?> team(Authentication actor){return ok(desk.team(actor));}
    @PostMapping("/team")
    public ResponseEntity<?> grant(Authentication actor,@Valid @RequestBody FrontDesk.Staff body){
        desk.assign(actor,body);return ok(null);
    }
    @DeleteMapping("/team/{id}")
    public ResponseEntity<?> revoke(Authentication actor,@PathVariable Long id){
        desk.revoke(actor,id);return ok(null);
    }
    @GetMapping(ROOT)
    public ResponseEntity<?> day(Authentication actor,@PathVariable String doctor,@PathVariable Long clinic,@RequestParam LocalDate date){
        return ok(desk.day(actor,doctor,clinic,date));
    }
    @PostMapping(ROOT+"/walk-ins")
    public ResponseEntity<?> walkIn(Authentication actor,@PathVariable String doctor,@PathVariable Long clinic,
            @Valid @RequestBody WalkIn.Intake body){
        return ok(desk.walkIn(actor,doctor,clinic,body));
    }
    @PostMapping(ROOT+"/code")
    public ResponseEntity<?> code(Authentication actor,@PathVariable String doctor,@PathVariable Long clinic,@Valid @RequestBody FrontDesk.Registration body){
        return ok(desk.register(actor,doctor,clinic,body,false));
    }
    @PostMapping(ROOT+"/book")
    public ResponseEntity<?> book(Authentication actor,@PathVariable String doctor,@PathVariable Long clinic,@Valid @RequestBody FrontDesk.Registration body){
        return ok(desk.register(actor,doctor,clinic,body,true));
    }
    @PostMapping(ROOT+"/queue/{action}")
    public ResponseEntity<?> control(Authentication actor,@PathVariable String doctor,@PathVariable Long clinic,
            @PathVariable DoctorWorkspace.Control action,@RequestBody DoctorWorkspace.Command body){
        desk.control(actor,doctor,clinic,action,body);return ok(null);
    }
    @PostMapping(ROOT+"/{id}/queue/{action}")
    public ResponseEntity<?> progress(Authentication actor,@PathVariable String doctor,@PathVariable Long clinic,@PathVariable UUID id,
            @PathVariable DoctorWorkspace.Action action,@RequestBody DoctorWorkspace.Transition body){
        desk.progress(actor,doctor,clinic,id,action,body);return ok(null);
    }
    @PostMapping(ROOT+"/{id}/cash")
    public ResponseEntity<?> cash(Authentication actor,@PathVariable String doctor,@PathVariable Long clinic,@PathVariable UUID id,
            @RequestBody Earnings.CollectionRequest body){
        return ok(desk.cash(actor,doctor,clinic,id,body));
    }
    @PostMapping(ROOT+"/{id}/reschedule")
    public ResponseEntity<?> move(Authentication actor,@PathVariable String doctor,@PathVariable Long clinic,@PathVariable UUID id,
            @Valid @RequestBody FrontDesk.Move body){
        return ok(desk.propose(actor,doctor,clinic,id,body));
    }
}
