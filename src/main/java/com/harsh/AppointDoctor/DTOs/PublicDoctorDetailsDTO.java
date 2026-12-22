package com.harsh.AppointDoctor.DTOs;

import java.util.List;

public record PublicDoctorDetailsDTO(
        String doctorId, String firstName, String lastName, String city, String state,
        double averageRating, int totalRatings, PublicDoctorSummaryDTO.Professional professional,
        Clinic clinicInfos, List<Degree> doctorEducation) {
    public record Clinic(String clinicName, String clinicAddress, String clinicCity, String clinicState,
                         String clinicPhone, String clinicEmail, String consultationDuration, List<Hours> operatingHours) {}
    public record Hours(String days, String open, String close, Boolean isClosedToday) {}
    public record Degree(String schoolName, String degreeName, int completionYear) {}
}
