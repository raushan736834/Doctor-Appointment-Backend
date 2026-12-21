package com.harsh.AppointDoctor.DTOs;

import com.harsh.AppointDoctor.Enums.Role;
import lombok.*;

import java.util.List;

@Data
@NoArgsConstructor
public class LoginResponse {
    private String message;
    private com.harsh.AppointDoctor.Enums.UserAccountStatus userStatus;
    private String accessToken;
    private String email;
    private List<Role> roles;
    private String fullname;

    // Constructor
    public LoginResponse(String message, String accessToken,String email, List<
            Role> roles,String fullname) {
        this.message = message;
        this.accessToken = accessToken;
        this.email = email;
        this.roles = roles;
        this.fullname = fullname;
    }

    @Override public String toString(){return "LoginResponse[redacted]";} }
