package com.harsh.AppointDoctor.DTOs.DoctorDTOs;

import com.harsh.AppointDoctor.Enums.Days;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

public final class ProfileEdits {
    private ProfileEdits() {}

    public record Personal(
            @NotBlank @Size(max=100) String firstName, @NotBlank @Size(max=100) String lastName,
            @NotNull @Pattern(regexp="[0-9]{10}") String phone, @NotNull @Past LocalDate dob,
            @NotBlank @Size(max=32) String gender, @NotBlank @Size(max=255) String address,
            @NotBlank @Size(max=100) String city, @NotBlank @Size(max=100) String state,
            @NotNull @Pattern(regexp="[0-9]{6}") String pincode,
            @Size(max=6990600) String profileImage) {}

    public record Professional(
            @jakarta.validation.constraints.NotNull java.time.LocalDate practiceStartDate, @NotBlank @Size(max=255) String specialization,
            @Size(max=255) String subSpeciality, @NotNull @Positive Integer consultationFees,
            @NotBlank @Size(max=255) String currentHospital, @NotBlank @Size(max=255) String medicalCouncil,
            @Size(max=255) String languageKnown) {}

    public record Degree(@NotBlank @Size(max=255) String schoolName,
                         @NotBlank @Size(max=255) String degreeName, @Min(1900) int completionYear) {}
    public record Education(@NotEmpty @Size(max=50) List<@NotNull @Valid Degree> education) {}

    public record Hours(@NotNull Days days, LocalTime open, LocalTime close, @NotNull Boolean isClosedToday) {}
    public record Clinic(
            @NotBlank @Size(max=255) String clinicName, @NotBlank @Size(max=100) String clinicType,
            @NotNull @Pattern(regexp="[0-9]{10}") String clinicPhone,
            @Email @NotBlank @Size(max=254) String clinicEmail, @Min(1800) int establishedYear,
            @NotBlank @Size(max=255) String clinicAddress, @NotBlank @Size(max=100) String clinicCity,
            @NotBlank @Size(max=100) String clinicState, @NotNull @Pattern(regexp="[0-9]{6}") String clinicPincode,
            @Min(1) @Max(1440) int consultationDuration,
            @NotEmpty @Size(max=7) List<@NotNull @Valid Hours> operatingHours) {}
}
