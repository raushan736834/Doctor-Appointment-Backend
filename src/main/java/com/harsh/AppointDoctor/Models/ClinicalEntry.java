package com.harsh.AppointDoctor.Models;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Getter
@Setter
public class ClinicalEntry {
    @Id @Column(length=36) private String id;
    @Column(length=36) private String patientId;
    private String doctorId;
    private UUID visitId;
    @Column(length=24) private String kind;
    @Column(columnDefinition="TEXT") private String content;
    private LocalDate followUp;
    private long recordedAt;
    @Column(length=32) private String fileType;
    @Lob @com.fasterxml.jackson.annotation.JsonIgnore private byte[] attachment;
}
