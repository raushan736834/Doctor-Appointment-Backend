package com.harsh.AppointDoctor.Models;

import com.harsh.AppointDoctor.Enums.AppointmentStatus;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import java.util.UUID;


@Entity
@Data
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "appointment_booking")
public class AppointmentBooking {
    @com.fasterxml.jackson.annotation.JsonIgnore private Integer queueToken;
    @com.fasterxml.jackson.annotation.JsonIgnore
    @Enumerated(EnumType.STRING)
    @Column(nullable=false,length=32,columnDefinition="varchar(32)")
    private com.harsh.AppointDoctor.Enums.ConsultationStatus consultationStatus =
        com.harsh.AppointDoctor.Enums.ConsultationStatus.SCHEDULED;

    @Id
    @Column(columnDefinition = "uuid")
    private UUID appointmentId;

    @PrePersist
    public void generateId() {
        if (this.appointmentId == null) {
            this.appointmentId = UUID.randomUUID();
        }
    }

    @Column(unique = true)
    @com.fasterxml.jackson.annotation.JsonIgnore
    private String requestKey;
    private String email;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private AppointmentStatus status;

    @com.fasterxml.jackson.annotation.JsonIgnore private Integer followUpFee;
    @com.fasterxml.jackson.annotation.JsonIgnore private java.time.LocalDate followUpFrom;
    @com.fasterxml.jackson.annotation.JsonIgnore private java.time.LocalDate followUpUntil;
    @com.fasterxml.jackson.annotation.JsonIgnore private java.time.LocalDate followUpReminder;
    @com.fasterxml.jackson.annotation.JsonIgnore private Integer agreedFee;
    private String reason;
    private String cancelledBy;
    @com.fasterxml.jackson.annotation.JsonIgnore private Long checkedInAt;
    @com.fasterxml.jackson.annotation.JsonIgnore private Long consultationStartedAt;
    @com.fasterxml.jackson.annotation.JsonIgnore private Long pendingCancellationEvent;
    @com.fasterxml.jackson.annotation.JsonIgnore private Long completedAt;
    @com.fasterxml.jackson.annotation.JsonIgnore private String completedBy;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "slot_id", nullable = false)
    private AppointmentSlot slot;


    @com.fasterxml.jackson.annotation.JsonProperty(access=com.fasterxml.jackson.annotation.JsonProperty.Access.WRITE_ONLY)
    @Column(length=36) private String patientIdentityId;
    private String fullName;
    private String patientEmail;
    private String selectedPayment;
    private String phone;
    private String selectedPatient;

    @OneToOne(mappedBy = "appointmentBooking", cascade = CascadeType.ALL)
    private Payment payment;
}
