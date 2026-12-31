package com.harsh.AppointDoctor.Models;

import jakarta.persistence.*;

@Entity
@org.hibernate.annotations.Immutable
public class DeskEvent {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) public Long id;
    public String doctorId;
    public Long clinicId;
    public String actor;
    public String operation;
    public String reference;
    public long occurredAt;
}
