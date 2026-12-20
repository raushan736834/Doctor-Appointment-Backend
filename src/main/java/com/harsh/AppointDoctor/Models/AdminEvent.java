package com.harsh.AppointDoctor.Models;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Getter
@NoArgsConstructor(access=AccessLevel.PROTECTED)
public class AdminEvent {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY)
    private Long id;
    private String actor;
    private String actionName;
    private String targetId;
    private long occurredAt;

    public AdminEvent(String actor, String actionName, String targetId) {
        this.actor=actor;
        this.actionName=actionName;
        this.targetId=targetId;
        this.occurredAt=System.currentTimeMillis();
    }
}
