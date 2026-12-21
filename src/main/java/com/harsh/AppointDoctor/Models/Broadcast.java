package com.harsh.AppointDoctor.Models;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "broadcast_job")
@Getter
@Setter
public class Broadcast {

    public enum Audience {
        PATIENTS, DOCTORS, ALL
    }

    public enum State {
        DRAFT, QUEUED, COMPLETE
    }

    @Id
    @Column(length = 36)
    private String id;

    private String actor;

    @Enumerated(EnumType.STRING)
    private Audience audience;

    private String title;

    @Column(length = 1000)
    private String message;

    @Enumerated(EnumType.STRING)
    private State state;

    private long createdAt;

    private Long confirmedAt;

    private int recipients;

    @Column(name = "`stored`", nullable = false)
    private int stored;

    private int skipped;
}