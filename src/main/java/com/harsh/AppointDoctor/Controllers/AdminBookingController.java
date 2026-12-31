package com.harsh.AppointDoctor.Controllers;

import com.harsh.AppointDoctor.DTOs.ApiResponse;
import com.harsh.AppointDoctor.Services.AdminSlots;
import com.harsh.AppointDoctor.Services.FrontDesk;
import com.harsh.AppointDoctor.Models.DoctorOnboarding.Doctor;
import jakarta.persistence.EntityManager;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.time.LocalDate;
import java.util.List;

@RestController
@RequiredArgsConstructor
@RequestMapping("/admin/bookings")
public class AdminBookingController {
    private final AdminSlots slots;
    private final FrontDesk desk;
    private final EntityManager db;

    private ResponseEntity<?> ok(Object value){
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.success(value,"OK",200));
    }

    @GetMapping("/doctors")
    public ResponseEntity<?> doctors(@RequestParam(defaultValue="") String q,@RequestParam(defaultValue="0") int page){
        return ok(slots.search(q,page));
    }

    record Options(Integer fee,List<AdminSlots.Item> openings){}
    @GetMapping("/{doctor}/openings")
    @Transactional(readOnly=true)
    public ResponseEntity<?> openings(@PathVariable String doctor,@RequestParam LocalDate date){
        var day=slots.day(doctor,date);
        var practice=db.find(Doctor.class,doctor).getProfessional();
        if(practice==null || practice.getConsultationFees()<0)
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        return ok(new Options(practice.getConsultationFees(),
            day.slots().stream().filter(item->"AVAILABLE".equals(item.state())).toList()));
    }

    @PostMapping("/{doctor}/code")
    public ResponseEntity<?> code(Authentication actor,@PathVariable String doctor,@Valid @RequestBody FrontDesk.Registration form){
        desk.adminBooking(actor,doctor,form,false);
        return ok(null);
    }

    @PostMapping("/{doctor}/book")
    public ResponseEntity<?> book(Authentication actor,@PathVariable String doctor,@Valid @RequestBody FrontDesk.Registration form){
        return ok(desk.adminBooking(actor,doctor,form,true));
    }
}
