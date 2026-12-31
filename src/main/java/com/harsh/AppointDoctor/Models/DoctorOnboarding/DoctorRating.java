package com.harsh.AppointDoctor.Models.DoctorOnboarding;

import com.harsh.AppointDoctor.Models.AppointmentBooking;
import com.harsh.AppointDoctor.Models.Users;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(
        name = "doctor_rating",
        uniqueConstraints = @UniqueConstraint(columnNames = "appointment_id")
)
@Data
@NoArgsConstructor
@AllArgsConstructor
public class DoctorRating {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "doctor_id")
    private Doctor doctor;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_email")
    private Users user;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "appointment_id")
    private AppointmentBooking appointment;

    private int rating;
    @Column(length = 1000)
    private String review;
    private boolean publishComment;
    @Enumerated(EnumType.STRING) @Column(length=32, columnDefinition="varchar(32)")
    private ReviewReply replyCode;
    public enum Reason { HARASSMENT, SPAM, DISCRIMINATION, PRIVACY, OTHER }
    public enum Moderation { PENDING, DISMISSED, HIDDEN }
    @Enumerated(EnumType.STRING) @Column(length=32, columnDefinition="varchar(32)")
    private Reason reportReason;
    private LocalDateTime reportedAt;
    @Enumerated(EnumType.STRING) @Column(length=32, columnDefinition="varchar(32)")
    private Moderation moderation;
    private boolean anonymous;
    private LocalDateTime createdAt;
}

