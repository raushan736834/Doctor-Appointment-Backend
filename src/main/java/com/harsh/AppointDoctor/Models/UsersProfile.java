package com.harsh.AppointDoctor.Models;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import lombok.Data;

@Data
@Entity
public class UsersProfile {

    @Id
    private String email;
    private String fullName;
    private String gender;
    private String phone;
    private String address;
    private String city;
    private String country;
    private String state;
    private Long pincode;


}
