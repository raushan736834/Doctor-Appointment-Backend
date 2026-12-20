package com.harsh.AppointDoctor.DTOs;

import lombok.Data;

@Data
public class SlotLockRequest {
    @jakarta.validation.constraints.NotBlank
    private String slotId;
}

