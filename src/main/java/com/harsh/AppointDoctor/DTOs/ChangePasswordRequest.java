package com.harsh.AppointDoctor.DTOs;

import lombok.Data;

@Data
@lombok.ToString(onlyExplicitlyIncluded=true)
public class ChangePasswordRequest {
    @jakarta.validation.constraints.NotBlank
    private String oldPassword;
    @jakarta.validation.constraints.NotBlank
    private String newPassword;
}
