package com.harsh.AppointDoctor.Models;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.util.UUID;
import lombok.Getter;
import lombok.Setter;

@Entity
@Getter
@Setter
@Table(name="visit_change_request",indexes={@Index(name="ix_change_original_slot",columnList="original_slot"),
    @Index(name="ix_change_proposed_slot",columnList="proposed_slot")})
public class VisitChangeRequest {
    @Id @Column(length=36) private String id;
    private UUID bookingId;
    private String originalSlot;
    private String proposedSlot;
    private LocalDateTime originalTime;
    private LocalDateTime proposedTime;
    private String requestedBy;
    @Column(length=16) private String requesterRole;
    private String patientAccount;
    @Column(length=20) private String decision;
    private long requestedAt;
    private long expiresAt;
    private Long decidedAt;
    private String decidedBy;
}
