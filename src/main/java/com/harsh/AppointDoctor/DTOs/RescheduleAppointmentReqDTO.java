package com.harsh.AppointDoctor.DTOs;

import lombok.Data;

import java.util.UUID;

@Data
public class RescheduleAppointmentReqDTO {
    @jakarta.validation.constraints.NotNull
    private UUID appointmentId;
    private String affectedSlotId;
    @jakarta.validation.constraints.NotBlank
    private String newSlotId;
    private String rescheduledBy;
}
