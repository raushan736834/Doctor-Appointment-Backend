package com.harsh.AppointDoctor.Models;

import jakarta.persistence.*;
import lombok.*;

@Entity @Getter @Setter
public class CredentialReview {
    @Id @Column(length=36) private String id;
    private String email;
    private String section;
    @Column(columnDefinition="LONGTEXT") private String previousJson;
    @Column(columnDefinition="LONGTEXT") private String proposedJson;
    private String decision="PENDING";
    private long submittedAt;
    private String reviewer;
    private Long reviewedAt;
    private String reason;
}
