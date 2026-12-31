package com.harsh.AppointDoctor.Models;

import jakarta.persistence.*;
import java.time.LocalDate;

@Entity
@Table(name="slot_cleanup_job")
public class SlotCleanupJob {
    @Id private int jobId;
    @Column(length=36) private String ownerId;
    @Column(length=20,nullable=false) private String runState;
    private long leaseUntil, startedMs, finishedMs, eligibleCount, deletedCount, heldCount, snapshotCount;
    private LocalDate cutoffDate;
    private boolean previewOnly;
}
