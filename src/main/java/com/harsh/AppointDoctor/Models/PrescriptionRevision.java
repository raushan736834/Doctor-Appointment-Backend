package com.harsh.AppointDoctor.Models;

import jakarta.persistence.*;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(uniqueConstraints = @UniqueConstraint(name = "uq_rx_visit_revision", columnNames = {"visit_id", "revision"}))
public class PrescriptionRevision {
    @Id @Column(length = 36)
    public String id;
    @Column(nullable = false)
    public UUID visitId;
    @Column(nullable = false)
    public int revision;
    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column(nullable = false, length = Integer.MAX_VALUE)
    public String payload;
    @Column(nullable = false, length = 128)
    public String seal;
}
