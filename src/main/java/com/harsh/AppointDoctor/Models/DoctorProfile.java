package com.harsh.AppointDoctor.Models;

import com.fasterxml.jackson.annotation.JsonManagedReference;
import jakarta.persistence.*;
import lombok.Data;
import lombok.ToString;

import java.util.ArrayList;
import java.util.List;

@Data
@Entity
public class DoctorProfile {
    @Id
    private String id;
    private String email;
    private String doctorName;
    private String phoneNumber;
    @Transient
    private String specialization;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name="specialist_id")
    @com.fasterxml.jackson.annotation.JsonIgnore
    private com.harsh.AppointDoctor.Models.Specialist catalogEntry;

    public String getSpecialization() {
        return catalogEntry == null ? specialization : catalogEntry.getSpecialist();
    }
    private int consultationFees;
    private int experienceYears;
    private String profilePhoto;
    private String gender;
    private String locality;
    private String clinicName;
    private String state;
    private String pincode;
    private String city;
    @OneToMany(mappedBy = "doctor", cascade = CascadeType.ALL, orphanRemoval = true,fetch = FetchType.EAGER)
    @JsonManagedReference
    @ToString.Exclude
    private List<Qualification> qualifications = new ArrayList<>();
}
