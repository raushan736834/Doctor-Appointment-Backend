package com.harsh.AppointDoctor.DTOs;

import lombok.Data;

@Data
@lombok.ToString(onlyExplicitlyIncluded=true)
public class LoginRequest {
    @jakarta.validation.constraints.NotBlank
    @jakarta.validation.constraints.Email @jakarta.validation.constraints.Size(max=254)
    private String email;
    @jakarta.validation.constraints.NotBlank
    private String password;
    @jakarta.validation.constraints.Size(max=6) private String adminCode;
}
