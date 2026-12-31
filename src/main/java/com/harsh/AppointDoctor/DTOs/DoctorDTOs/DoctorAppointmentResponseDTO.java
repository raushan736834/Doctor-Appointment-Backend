package com.harsh.AppointDoctor.DTOs.DoctorDTOs;

import com.harsh.AppointDoctor.Enums.AppointmentStatus;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;

@Data

@NoArgsConstructor
public class DoctorAppointmentResponseDTO {
    private UUID appointmentId;

    private String patientName;
    private String patientEmail;
    private String phone;

    private LocalDate appointmentDate;
    private LocalTime appointmentTime;

    private AppointmentStatus status;

    private String paymentType;
    private int consultationFees;
    private boolean noShow;
    private boolean inPersonWalkIn;
    private com.harsh.AppointDoctor.Enums.ConsultationStatus phase;
    private Integer token;
    private boolean pending;
    @com.fasterxml.jackson.annotation.JsonIgnore private boolean proposalEligible;
    private Long rescheduleUntil;

    public DoctorAppointmentResponseDTO(UUID id, String name, String email, String phone, LocalDate date,
            LocalTime time, AppointmentStatus status, String payment, int fee, boolean missed, boolean eligible, boolean inPersonWalkIn,
            com.harsh.AppointDoctor.Enums.ConsultationStatus phase, Integer token, boolean pending) {
        this.phase=phase;
        this.token=token;
        this.pending=pending;
        this.inPersonWalkIn=inPersonWalkIn;
        this.appointmentId=id;
        this.patientName=name;
        this.patientEmail=email;
        this.phone=phone;
        this.appointmentDate=date;
        this.appointmentTime=time;
        this.status=status;
        this.paymentType=payment;
        this.consultationFees=fee;
        this.noShow=missed;
        this.proposalEligible=eligible;
    }
}
