package com.harsh.AppointDoctor.DTOs;

import com.harsh.AppointDoctor.Enums.Role;
import lombok.AllArgsConstructor;
import lombok.Data;

import java.util.List;

@Data
@AllArgsConstructor
public class UserInfoResponse {
    private String email;
    private String fullname;
    private List<Role> roles;
    @lombok.ToString.Exclude
    private String accessToken;
    private com.harsh.AppointDoctor.Enums.UserAccountStatus userStatus;
}
