package com.harsh.AppointDoctor.Models;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import lombok.*;

@Entity @Getter @Setter
public class CredentialReview {
    @Id @Column(length=36) private String id;
    private String email;
    private String section;
    @JdbcTypeCode(SqlTypes.LONGVARCHAR) private String previousJson;
    @JdbcTypeCode(SqlTypes.LONGVARCHAR) private String proposedJson;
    private String decision="PENDING";
    private long submittedAt;
    private String reviewer;
    private Long reviewedAt;
    private String reason;
}
