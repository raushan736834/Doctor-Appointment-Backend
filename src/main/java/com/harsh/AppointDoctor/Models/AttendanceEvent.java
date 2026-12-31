package com.harsh.AppointDoctor.Models;

import jakarta.persistence.*;
import java.util.UUID;

@Entity
@org.hibernate.annotations.Immutable
public class AttendanceEvent {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) public Long id;
    public UUID visitId;
    public String doctorId;
    public String actor;
    public String outcome;
    public String previousPhase;
    public long recordedAt;
}
