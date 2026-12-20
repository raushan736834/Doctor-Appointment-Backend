package com.harsh.AppointDoctor.DTOs;

import com.harsh.AppointDoctor.Models.AppointmentBooking;
import com.harsh.AppointDoctor.Models.Payment;
import lombok.Data;

@Data
public class AppointmentBookingRequest {
    @jakarta.validation.constraints.NotBlank
    private String slotId;
    @jakarta.validation.constraints.NotNull
    private AppointmentBooking formData;
    private Payment payment;
}
