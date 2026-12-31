package com.harsh.AppointDoctor.Controllers;

import com.harsh.AppointDoctor.DTOs.ApiResponse;
import com.harsh.AppointDoctor.DTOs.DoctorDTOs.DoctorAppointmentResponseDTO;
import com.harsh.AppointDoctor.Enums.AppointmentStatus;
import com.harsh.AppointDoctor.Services.DoctorAppointmentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.web.PagedResourcesAssembler;
import org.springframework.hateoas.EntityModel;
import org.springframework.hateoas.PagedModel;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.nio.file.AccessDeniedException;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@RequestMapping("/appointment/doctor")
@RestController
@RequiredArgsConstructor
@Slf4j
public class DoctorAppointmentController {

    private final DoctorAppointmentService appointmentService;

    @GetMapping("/appointment-count/{doctorId}")
    public ResponseEntity<ApiResponse<?>> getDoctorAppointmentCount(@PathVariable String doctorId, Authentication authentication) {
        if (!doctorId.equals(appointmentService.extractDoctorId(authentication))) {
            throw new org.springframework.security.access.AccessDeniedException("Access denied");
        }
        try {
            long bookingsCount = appointmentService.doctorAllAppointment(doctorId);
            return ResponseEntity.ok(ApiResponse.success(bookingsCount,"",200));
        } catch (Exception e) {
            log.error("Error fetching doctor appointments ({})", e.getClass().getSimpleName());

            throw new RuntimeException("Error Fetching Appointment");
        }
    }

    @GetMapping("/appointments/{doctorId}")
    public ResponseEntity<ApiResponse<PagedModel<EntityModel<DoctorAppointmentResponseDTO>>>>
    getDoctorAppointmentForToday(
            @PathVariable String doctorId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "5") int size,
            @RequestParam LocalDate startDate,
            @RequestParam LocalDate endDate,
            @RequestParam(defaultValue = "BOOKED") List<AppointmentStatus> statuses,
            @RequestParam(defaultValue = "false") boolean walkInsOnly,
            Authentication authentication,
            PagedResourcesAssembler<DoctorAppointmentResponseDTO> assembler
    ) {

        // 🔐 SECURITY CHECK
        if (!doctorId.equals(appointmentService.extractDoctorId(authentication))) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(ApiResponse.error("You are not allowed to access this doctor's appointments", 403));
        }

        Page<DoctorAppointmentResponseDTO> pageResult =
                appointmentService.getDoctorAppointments(
                        doctorId, page, size, statuses, startDate, endDate, walkInsOnly
                );

        PagedModel<EntityModel<DoctorAppointmentResponseDTO>> model =
                assembler.toModel(pageResult);

        return ResponseEntity.ok(ApiResponse.success(model, "", 200));
    }

    @org.springframework.web.bind.annotation.PutMapping("/mark-complete/{appointmentId}")
    public ResponseEntity<ApiResponse<?>> markAppointmentAsComplete(
            @PathVariable UUID appointmentId,
            Authentication authentication
    ) {
        return ResponseEntity.status(409).body(ApiResponse.error("Sign the consultation to complete it",409));
    }
}
