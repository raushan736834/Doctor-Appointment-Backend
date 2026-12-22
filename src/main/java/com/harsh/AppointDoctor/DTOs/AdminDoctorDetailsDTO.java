package com.harsh.AppointDoctor.DTOs;

import com.harsh.AppointDoctor.Enums.AccountStatus;
import com.harsh.AppointDoctor.Models.DoctorOnboarding.Doctor;
import java.util.List;

/** Admin verification screen only. Independent of the self-service profile model. */
public record AdminDoctorDetailsDTO(Profile profile, AccountStatus status, String reviewId,
        String reason, String reviewedBy, Long reviewedAt) {
    public record Profile(Personal personalInfo, Professional professionalInfo, List<Degree> education,
                          Clinic clinicInfos, List<Document> documents) {}
    public record Personal(String firstName, String lastName, String email, String phone, String gender,
                           String dob, String address, String city, String state, String pincode) {}
    public record Professional(String specialization, String medicalLicenseNumber, String medicalCouncil,
                               String yearOfExp, String currentHospital) {}
    public record Degree(String schoolName, String degreeName, int completionYear) {}
    public record Clinic(String clinicName, String clinicAddress, String clinicCity, String clinicState,
                         List<Hours> operatingHours) {}
    public record Hours(String days, String open, String close, Boolean isClosedToday) {}
    public record Document(String fileName, byte[] fileData) {}

    public static AdminDoctorDetailsDTO from(Doctor d) {
        var p = d.getProfessional();
        var c = d.getClinicInfos();
        var profile = new Profile(
                new Personal(d.getFirstName(), d.getLastName(), d.getEmail(), d.getPhone(), d.getGender(),
                        d.getDob(), d.getAddress(), d.getCity(), d.getState(), d.getPincode()),
                p == null ? null : new Professional(p.getSpecialization(), p.getMedicalLicenseNumber(),
                        p.getMedicalCouncil(), p.getYearOfExp(), p.getCurrentHospital()),
                d.getDoctorEducation().stream().map(e -> new Degree(
                        e.getSchoolName(), e.getDegreeName(), e.getCompletionYear())).toList(),
                c == null ? null : new Clinic(c.getClinicName(), c.getClinicAddress(), c.getClinicCity(),
                        c.getClinicState(), c.getOperatingHours().stream().map(h -> new Hours(
                        h.getDays() == null ? null : h.getDays().name(), h.getOpen(), h.getClose(),
                        h.getIsClosedToday())).toList()),
                d.getDocuments().stream().map(doc -> new Document(doc.getFileName(), doc.getFileData())).toList());
        return new AdminDoctorDetailsDTO(profile, d.getAccountStatus(), d.getReviewId(),
                d.getRejectionReason(), d.getReviewedBy(), d.getReviewedAt());
    }

    @Override public String toString() { return "AdminDoctorDetailsDTO[redacted]"; }
}
