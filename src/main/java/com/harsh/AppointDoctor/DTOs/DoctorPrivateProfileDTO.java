package com.harsh.AppointDoctor.DTOs;

import com.harsh.AppointDoctor.DTOs.DoctorDTOs.*;
import com.harsh.AppointDoctor.Models.DoctorProfile;
import java.util.List;

/** Authenticated profile editor and onboarding. Avoid generated toString on private data. */
@lombok.Getter
@lombok.Setter
public final class DoctorPrivateProfileDTO {
    private DoctorPersonalProfileResponse personalInfo;
    private DoctorProfessionalDetailsResponse professionalInfo;
    private List<DoctorEducationalDetailsResponse> education;
    private DoctorClinicResponse clinicInfos;
    private List<DoctorDocumentResponse> documents;

    public record Legacy(String id, String doctorName, String email, String phoneNumber, String specialization,
                         int consultationFees, int experienceYears, String profilePhoto, String gender,
                         String locality, String clinicName, String city, String state, String pincode,
                         List<Degree> qualifications) {
        @Override public String toString() { return "Legacy[redacted]"; }
    }
    public record Degree(String qualification, String college, int completionYear, boolean qualificationValidInCountry) {}

    public static Legacy legacy(DoctorProfile d) {
        return new Legacy(d.getId(), d.getDoctorName(), d.getEmail(), d.getPhoneNumber(), d.getSpecialization(),
                d.getConsultationFees(), d.getExperienceYears(), d.getProfilePhoto(), d.getGender(), d.getLocality(),
                d.getClinicName(), d.getCity(), d.getState(), d.getPincode(), d.getQualifications().stream()
                .map(q -> new Degree(q.getQualification(), q.getCollege(), q.getCompletionYear(),
                        q.isQualificationValidInCountry())).toList());
    }
}
