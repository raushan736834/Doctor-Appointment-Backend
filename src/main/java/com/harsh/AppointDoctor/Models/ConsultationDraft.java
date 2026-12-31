package com.harsh.AppointDoctor.Models;

import jakarta.persistence.*;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import lombok.*;

@Entity @Getter @Setter
public class ConsultationDraft {
    @Id private UUID visitId;
    private String doctorId;
    @Column(length=36) private String patientId;
    private long editNumber;
    private long savedAt;
    @JdbcTypeCode(SqlTypes.LONGVARCHAR) 
    private String body;
}
