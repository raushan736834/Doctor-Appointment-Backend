package com.harsh.AppointDoctor.Models;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name="broadcast_job")
@Getter @Setter
public class Broadcast {
    public enum Audience { PATIENTS, DOCTORS, ALL }
    public enum State { DRAFT, QUEUED, COMPLETE, FAILED }
    @Id @Column(length=36) private String id;
    private String actor;
    @Enumerated(EnumType.STRING) private Audience audience;
    private String title;
    @Column(length=1000) private String message;
    @Enumerated(EnumType.STRING)
    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.VARCHAR)
    @Column(length=20,nullable=false)
    private State state=State.DRAFT;
    private long createdAt;
    private Long confirmedAt;
    private Long scheduledAt;
    private long dueAt;
    private int failures;
    @Column(length=64) private String lastFailure;
    private Long lastFailureAt;
    private int recipients;
    // STORED is a reserved keyword in MySQL. Hibernate quotes this identifier per dialect.
    @Column(name = "`stored`", nullable = false)
    private int stored;
    private int skipped;
}
