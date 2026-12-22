package com.harsh.AppointDoctor.DTOs;

import com.harsh.AppointDoctor.Models.DoctorOnboarding.Doctor;
import com.harsh.AppointDoctor.Models.DoctorProfile;
import com.harsh.AppointDoctor.DTOs.PublicDoctorDetailsDTO.*;
import java.util.List;

/** Map only approved public fields. City and state come from the clinic. */
public final class PublicDoctor {
    private PublicDoctor() {}

    public static DoctorSearchResponseDTO legacy(DoctorProfile d) {
        return new DoctorSearchResponseDTO(d.getId(), d.getId(), d.getDoctorName(), d.getSpecialization(),
                d.getConsultationFees(), d.getExperienceYears(), d.getClinicName(), d.getCity(), d.getState());
    }

    public static PublicDoctorSummaryDTO summary(Doctor d) {
        var p = d.getProfessional();
        var c = d.getClinicInfos();
        return new PublicDoctorSummaryDTO(d.getDoctorId(), d.getFirstName(), d.getLastName(),
                c == null ? null : c.getClinicCity(), c == null ? null : c.getClinicState(),
                d.getAverageRating(), d.getTotalRatings(),
                p == null ? null : new PublicDoctorSummaryDTO.Professional(
                        p.getSpecialization(), p.getYearOfExp(), p.getConsultationFees()),
                c == null ? null : new PublicDoctorSummaryDTO.Clinic(
                        c.getClinicName(), c.getClinicCity(), c.getClinicState()));
    }

    public static PublicDoctorDetailsDTO detail(Doctor d) {
        var summary = summary(d);
        var c = d.getClinicInfos();
        var clinic = c == null ? null : new Clinic(c.getClinicName(), c.getClinicAddress(),
                c.getClinicCity(), c.getClinicState(), c.getClinicPhone(), c.getClinicEmail(), c.getConsultationDuration(),
                c.getOperatingHours() == null ? List.of() : c.getOperatingHours().stream()
                        .map(h -> new Hours(h.getDays() == null ? null : h.getDays().name(),
                                h.getOpen(), h.getClose(), h.getIsClosedToday())).toList());
        return new PublicDoctorDetailsDTO(summary.doctorId(), summary.firstName(), summary.lastName(),
                summary.city(), summary.state(), summary.averageRating(), summary.totalRatings(),
                summary.professional(), clinic, d.getDoctorEducation() == null ? List.of() :
                d.getDoctorEducation().stream().map(e -> new Degree(
                        e.getSchoolName(), e.getDegreeName(), e.getCompletionYear())).toList());
    }
}
