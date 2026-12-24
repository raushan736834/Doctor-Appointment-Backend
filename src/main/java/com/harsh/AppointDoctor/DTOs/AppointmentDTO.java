package com.harsh.AppointDoctor.DTOs;

import lombok.Getter;
import lombok.Setter;

import java.util.UUID;

@Getter
@Setter
public class AppointmentDTO {
    @jakarta.validation.constraints.NotNull
    private UUID appointmentId;
    private String affectedSlotId;
    private String reason;
    private String cancelledBy;
}
