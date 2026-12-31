package com.harsh.AppointDoctor.Models;

import jakarta.persistence.*;
import java.time.LocalDate;
import java.util.UUID;

@Entity
public class FollowUp {
    public enum Policy { REGULAR, FREE, DISCOUNT }

    @Id public UUID sourceId;
    public long revision;
    public LocalDate dueDate;
    public LocalDate validUntil;
    @Enumerated(EnumType.STRING) public Policy policy;
    public int discount;
    public int fee;
    @Column(unique = true) public UUID bookingId;
    public LocalDate reminderOn;
}
