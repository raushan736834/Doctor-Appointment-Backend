package com.harsh.AppointDoctor.Models;

import com.harsh.AppointDoctor.Enums.Role;
import jakarta.persistence.*;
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
    @jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Email @jakarta.validation.constraints.Size(max=254)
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
