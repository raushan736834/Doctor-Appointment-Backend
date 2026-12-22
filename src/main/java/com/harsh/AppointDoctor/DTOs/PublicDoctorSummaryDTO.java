package com.harsh.AppointDoctor.DTOs;

/** Compact results for keyword search, autocomplete and the assistant. */
public record PublicDoctorSummaryDTO(
        String doctorId, String firstName, String lastName, String city, String state,
        double averageRating, int totalRatings, Professional professional, Clinic clinicInfos) {
    public record Professional(String specialization, String yearOfExp, int consultationFees) {}
    public record Clinic(String clinicName, String clinicCity, String clinicState) {}
}
