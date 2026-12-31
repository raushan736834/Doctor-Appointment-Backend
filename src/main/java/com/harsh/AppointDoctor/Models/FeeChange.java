package com.harsh.AppointDoctor.Models;

import jakarta.persistence.*;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

@Entity
@Immutable
public class FeeChange {
    @Id public UUID id;
    public String doctorId;
    public long changedAtMs;
    public int previousFee;
    public int newFee;

    protected FeeChange() {}

    public FeeChange(String doctor, int previous, int updated, long at) {
        id = UUID.randomUUID();
        doctorId = doctor;
        previousFee = previous;
        newFee = updated;
        changedAtMs = at;
    }
}
