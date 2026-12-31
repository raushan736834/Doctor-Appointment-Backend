package com.harsh.AppointDoctor.Models;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(uniqueConstraints = @UniqueConstraint(name = "uq_rx_template_name", columnNames = {"doctor_id", "name"}))
public class PrescriptionTemplate {
    @Id @Column(length = 36)
    public String id;
    @Column(nullable = false)
    public String doctorId;
    @Column(nullable = false, length = 80)
    public String name;
    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column(nullable = false, length = Integer.MAX_VALUE)
    public String body;
}
