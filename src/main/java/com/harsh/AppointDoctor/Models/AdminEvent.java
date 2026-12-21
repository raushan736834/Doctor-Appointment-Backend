package com.harsh.AppointDoctor.Models;

import jakarta.persistence.*;
import lombok.Getter;

@Entity
@Getter
public class AdminEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String actor;
    private String actionName;
    private String targetId;
    private long occurredAt;

    @Column(length = 300)
    private String reason;

    protected AdminEvent() {
        // Required by JPA.
    }

    public AdminEvent(
            String actor,
            String actionName,
            String targetId
    ) {
        this(actor, actionName, targetId, null);
    }

    public AdminEvent(
            String actor,
            String actionName,
            String targetId,
            String reason
    ) {
        this.actor = actor;
        this.actionName = actionName;
        this.targetId = targetId;
        this.reason = reason;
        this.occurredAt = System.currentTimeMillis();
    }
}