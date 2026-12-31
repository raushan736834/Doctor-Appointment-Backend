package com.harsh.AppointDoctor.Models;

import jakarta.persistence.*;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

@Entity
@Immutable
public class CashReceipt {
    @Id public UUID appointmentId;
    @Column(unique = true, length = 36) public String receiptNumber;
    public String doctorId;
    public String collector;
    public long collectedAtMs;
    public long amountPaise;
    public boolean manualFee;
}
