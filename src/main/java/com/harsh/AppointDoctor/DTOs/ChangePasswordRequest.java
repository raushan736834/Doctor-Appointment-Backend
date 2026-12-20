package com.harsh.AppointDoctor.DTOs;

import lombok.Data;

@Data
public class ChangePasswordRequest {
    @jakarta.validation.constraints.NotBlank
    private String oldPassword;
    @jakarta.validation.constraints.NotBlank
    private String newPassword;
}
