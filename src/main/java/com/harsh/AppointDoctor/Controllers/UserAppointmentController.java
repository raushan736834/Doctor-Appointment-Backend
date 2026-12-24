package com.harsh.AppointDoctor.Controllers;

import com.harsh.AppointDoctor.DTOs.*;
import com.harsh.AppointDoctor.Services.UserAppointmentService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;

import org.springframework.web.bind.annotation.*;
import com.harsh.AppointDoctor.Enums.AppointmentFilter;
import org.springframework.data.domain.*;

@RequestMapping("/appointment/user")
@RestController
@RequiredArgsConstructor
public class UserAppointmentController {

    private final UserAppointmentService appointmentService;

    private final com.harsh.AppointDoctor.Services.DoctorWorkspace desk;

    @GetMapping("/queue")
    public ResponseEntity<?> queue(Authentication patient){
        return ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore())
            .body(ApiResponse.success(desk.mine(patient.getName()),"Your queue",200));
    }

    @GetMapping("/checkout-status")
    public ResponseEntity<?> checkoutStatus(@RequestParam String slotId, @RequestParam long started,
                                             Authentication patient) {
        var result = appointmentService.checkoutStatus(slotId, started, patient.getName());
        return ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore())
                .body(ApiResponse.success(result, "Checkout status", 200));
    }

    @PostMapping("/book-appointment")
    public ResponseEntity<ApiResponse<?>> bookAppointment(
            @jakarta.validation.Valid @RequestBody AppointmentBookingRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            Authentication authentication) {
        var booking = appointmentService.confirmBooking(request.getSlotId(), request.getFormData(),
                request.getPayment(), authentication.getName(), key);
        return ResponseEntity.ok(ApiResponse.success(booking.getAppointmentId(), "Appointment booked", 200));
    }

    @GetMapping("/appointments/{id}/receipt")
    public ResponseEntity<?> receipt(@PathVariable java.util.UUID id, Authentication patient) {
        var receipt = appointmentService.receipt(id, patient.getName());
        if (receipt.isEmpty()) return ResponseEntity.notFound().build();
        return ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore())
                .body(ApiResponse.success(receipt.get(), "Appointment details", 200));
    }

    @GetMapping("/appointments/{id}/cancellation-policy")
    public ApiResponse<?> policy(Authentication authentication, @PathVariable java.util.UUID id) {
        return ApiResponse.success(java.util.Map.of("eligible",
                appointmentService.mayCancel(authentication.getName(), id)), "Cancellation eligibility", 200);
    }

    @GetMapping("/appointments")
    public ApiResponse<?> list(Authentication authentication,
                              @RequestParam(defaultValue = "ALL") AppointmentFilter filter,
                              @RequestParam(defaultValue = "0") int page,
                              @RequestParam(defaultValue = "10") int size) {
        if (page < 0 || size < 1 || size > 100 || (long) page * size > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Invalid pagination");
        }
        var result = appointmentService.list(authentication.getName(), filter, PageRequest.of(page, size));
        return ApiResponse.success(java.util.Map.of(
                "content", result.getContent(), "number", page, "size", size,
                "totalElements", result.getTotalElements(), "totalPages", result.getTotalPages(),
                "last", result.isLast()), "Appointments fetched", 200);
    }
}
