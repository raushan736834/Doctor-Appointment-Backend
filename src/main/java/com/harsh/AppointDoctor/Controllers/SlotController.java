package com.harsh.AppointDoctor.Controllers;

import com.harsh.AppointDoctor.DTOs.ApiResponse;
import com.harsh.AppointDoctor.DTOs.SlotLockRequest;
import com.harsh.AppointDoctor.Enums.SlotStatus;
import com.harsh.AppointDoctor.Models.AppointmentSlot;
import com.harsh.AppointDoctor.Repo.AppointmentSlotRepo;
import com.harsh.AppointDoctor.Services.SlotLockService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/slots")
@RequiredArgsConstructor
@Slf4j
public class SlotController {

    private final AppointmentSlotRepo slotRepo;
    private final SlotLockService lockService;
    private final java.time.Clock clock;

    @PostMapping("/lock")
    public ResponseEntity<ApiResponse<?>> lockSlot(
            @jakarta.validation.Valid @RequestBody SlotLockRequest req,
            Authentication authentication
    ) {


        if (authentication == null || !authentication.isAuthenticated()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(ApiResponse.error("User not authenticated",401));
        }

        UserDetails userDetails = (UserDetails) authentication.getPrincipal();
        String userEmail = userDetails.getUsername();

        AppointmentSlot slot = slotRepo.findById(req.getSlotId())
                .orElseThrow(() -> new RuntimeException("Slot not found"));

        if (slot.getDoctor().getAccountStatus() != com.harsh.AppointDoctor.Enums.AccountStatus.COMPLETE || slot.isUnavailable() || slot.getStatus() != SlotStatus.AVAILABLE || !slot.getSlotDate().atTime(slot.getSlotTime()).isAfter(java.time.LocalDateTime.now(clock))) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiResponse.error("Slot already booked",409));
        }

        boolean locked = lockService.lockSlot(
                slot.getDoctor().getDoctorId(),
                slot.getSlotDate(),
                slot.getSlotTime(),
                userEmail
        );

        if (!locked) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiResponse.error("Slot is locked by another user", 409));
        }

        return ResponseEntity.ok().header("X-Reservation-Start", Long.toString(clock.millis()))
                .body(ApiResponse.success(null,"Slot locked successfully", 200));
    }

    public record Checkout(String slotId, String doctorId, String slotDate, String slotTime,
                           String zone, long remainingMs) {}

    @PostMapping("/checkout")
    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public ResponseEntity<ApiResponse<?>> checkout(
            @jakarta.validation.Valid @RequestBody SlotLockRequest request, Authentication patient) {
        var slot = slotRepo.findById(request.getSlotId()).orElse(null);
        if (slot != null && !slot.isUnavailable() && slot.getStatus() == SlotStatus.AVAILABLE
                && slot.getDoctor().getAccountStatus() == com.harsh.AppointDoctor.Enums.AccountStatus.COMPLETE) {
            var start = slot.getSlotDate().atTime(slot.getSlotTime()).atZone(clock.getZone()).toInstant();
            long ttl = Math.min(lockService.remainingMillis(slot, patient.getName()),
                    java.time.Duration.between(clock.instant(), start).toMillis());
            if (ttl > 0) {
                var checkout = new Checkout(slot.getSlotId(), slot.getDoctor().getDoctorId(),
                        slot.getSlotDate().toString(), slot.getSlotTime().toString(), clock.getZone().getId(), ttl);
                return ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore())
                        .body(ApiResponse.success(checkout, "Reservation verified", 200));
            }
        }
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(ApiResponse.error("Reservation unavailable", 409));
    }

    @PostMapping("/unlock")
    public ResponseEntity<ApiResponse<?>> unlockSlot(
            @jakarta.validation.Valid @RequestBody SlotLockRequest req,
            Authentication authentication
    ) {
        if (authentication == null || !authentication.isAuthenticated()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(ApiResponse.error("User not authenticated",401));
        }

        UserDetails userDetails = (UserDetails) authentication.getPrincipal();
        String userEmail = userDetails.getUsername();

        AppointmentSlot slot = slotRepo.findById(req.getSlotId())
                .orElseThrow(() -> new RuntimeException("Slot not found"));


        lockService.releaseLock(
                slot,
                userEmail
        );


        return ResponseEntity.ok(ApiResponse.success(null,"Slot unlocked successfully", 200));
    }
}

