package com.harsh.AppointDoctor.Controllers;


import com.harsh.AppointDoctor.DTOs.ApiResponse;
import com.harsh.AppointDoctor.DTOs.AppointmentDTO;
import com.harsh.AppointDoctor.DTOs.RescheduleAppointmentReqDTO;
import com.harsh.AppointDoctor.Services.CommonAppointmentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RequestMapping("/appointment/common")
@RestController
@RequiredArgsConstructor
@Slf4j
public class CommonAppointmentController {

    private final CommonAppointmentService appointmentService;

    @PutMapping("/cancel-appointment")
    public ResponseEntity<ApiResponse<?>> cancelAppointment(
            @jakarta.validation.Valid @RequestBody AppointmentDTO appointmentDTO, Authentication authentication
    ) {
        var status = appointmentService.cancelAppointment(appointmentDTO, authentication);

        return ResponseEntity.ok(
                ApiResponse.success(java.util.Map.of("status", status, "appointmentId", appointmentDTO.getAppointmentId()),
                        status == com.harsh.AppointDoctor.Enums.AppointmentStatus.CANCEL_PENDING
                                ? "Cancellation pending" : "Appointment cancelled", 200)
        );
    }

    @PutMapping("/reschedule-appointment")
    public ResponseEntity<ApiResponse<?>> rescheduleAppointment(
            @jakarta.validation.Valid @RequestBody RescheduleAppointmentReqDTO req,
            Authentication authentication
    ) {
        var result=appointmentService.rescheduleAppointment(req, authentication);

        return ResponseEntity.ok(
                ApiResponse.success(result, "PENDING_PATIENT".equals(result)?"Awaiting patient approval":"Appointment rescheduled", 200)
        );
    }

}
