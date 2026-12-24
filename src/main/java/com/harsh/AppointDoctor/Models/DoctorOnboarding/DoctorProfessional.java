package com.harsh.AppointDoctor.Models.DoctorOnboarding;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.Data;
import lombok.ToString;

@Data
@Entity
public class DoctorProfessional {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(unique = true)
    private String medicalLicenseNumber;
    private String yearOfExp;
    private java.time.LocalDate practiceStartDate;
    public String getYearOfExp() { return com.harsh.AppointDoctor.PracticeExperience.years(practiceStartDate, yearOfExp); }
    @Transient
    private String specialization;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name="specialist_id")
    @com.fasterxml.jackson.annotation.JsonIgnore
    private com.harsh.AppointDoctor.Models.Specialist catalogEntry;

    public String getSpecialization() {
        return catalogEntry == null ? specialization : catalogEntry.getSpecialist();
    }
    private String subSpeciality;
    private int consultationFees;
    private String currentHospital;
    private String bio;
    private String medicalCouncil;
    private String languageKnown;

    @OneToOne
    @JoinColumn(name = "email", referencedColumnName = "email", nullable = false)
    @ToString.Exclude
    @JsonIgnore
    private Doctor doctor;
}
