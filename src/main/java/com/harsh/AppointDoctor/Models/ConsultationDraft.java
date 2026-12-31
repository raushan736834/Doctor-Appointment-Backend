package com.harsh.AppointDoctor.Models;

import jakarta.persistence.*;
import java.util.UUID;
import lombok.*;

@Entity @Getter @Setter
public class ConsultationDraft {
    @Id private UUID visitId;
    private String doctorId;
    @Column(length=36) private String patientId;
    private long editNumber;
    private long savedAt;
    @Column(columnDefinition="LONGTEXT") private String body;
}
