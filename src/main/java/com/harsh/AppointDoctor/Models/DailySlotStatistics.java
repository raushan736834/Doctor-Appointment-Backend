package com.harsh.AppointDoctor.Models;

import jakarta.persistence.*;
import java.time.LocalDate;

@Entity
@Table(name="daily_slot_statistics",uniqueConstraints=@UniqueConstraint(name="uq_daily_slot_stats",columnNames={"slot_date","doctor_id"}))
public class DailySlotStatistics {
    @Id @Column(length=36) private String id;
    @Column(name="doctor_id",nullable=false) private String doctorId;
    @Column(name="slot_date",nullable=false) private LocalDate slotDate;
    private int generatedCount, booked, closedCount, capacityCount, deletedCount;
    private long capturedMs;
}
