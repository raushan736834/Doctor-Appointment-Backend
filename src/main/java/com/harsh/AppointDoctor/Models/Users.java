package com.harsh.AppointDoctor.Models;

import com.harsh.AppointDoctor.Enums.Role;
import jakarta.persistence.*;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Entity
@Data
@lombok.ToString(onlyExplicitlyIncluded=true)
@NoArgsConstructor
@AllArgsConstructor
public class Users {
    @Id
    @Column(length = 255, nullable = false)
    @NotBlank
    @Email
    @Pattern(
            regexp = "(?s).{1,254}",
            message = "Email must be at most 254 characters"
    )
    private String email;
    private String firstName;
    private String lastName;
    private String password;
    @ElementCollection(fetch = FetchType.EAGER)
    @Enumerated(EnumType.STRING)
    @CollectionTable(
            name = "user_roles",
            joinColumns = @JoinColumn(name = "user_email")
    )
    @Column(name = "role") // Store enum name (not ordinal) in DB
    private List<Role> roles; // e.g., [USER, ADMIN]
    private int otp;
    @com.fasterxml.jackson.annotation.JsonIgnore
    @Enumerated(EnumType.STRING)
    @Column(nullable=false,length=16)
    private com.harsh.AppointDoctor.Enums.UserAccountStatus userStatus=com.harsh.AppointDoctor.Enums.UserAccountStatus.ACTIVE;
    @com.fasterxml.jackson.annotation.JsonIgnore
    private long sessionVersion;
    @Version @com.fasterxml.jackson.annotation.JsonIgnore
    private long rowVersion;
}
