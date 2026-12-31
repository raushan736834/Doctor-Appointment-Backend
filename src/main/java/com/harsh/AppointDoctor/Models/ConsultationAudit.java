package com.harsh.AppointDoctor.Models;

import jakarta.persistence.*;
import java.util.UUID;
import lombok.*;
import org.hibernate.annotations.Immutable;

@Entity @Immutable @NoArgsConstructor @AllArgsConstructor
public class ConsultationAudit {
    @Id @Column(length=36) private String id;
    private UUID visitId;
    private String actor;
    @Column(length=48) private String operation;
    private long occurredAt;
}
