package com.harsh.AppointDoctor.Models;

import jakarta.persistence.*;
import java.util.UUID;
import lombok.*;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity @Getter @Immutable @NoArgsConstructor @AllArgsConstructor
@Table(uniqueConstraints=@UniqueConstraint(columnNames={"visit_id","revision"}))
public class SignedConsultation {
    @Id @Column(length=36) private String id;
    @Column(name="visit_id") private UUID visitId;
    private int revision;
    @JdbcTypeCode(SqlTypes.LONGVARCHAR) private String payload;
    @Column(length=128) private String seal;
}
