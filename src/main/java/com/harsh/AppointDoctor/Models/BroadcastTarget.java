package com.harsh.AppointDoctor.Models;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name="broadcast_target")
@IdClass(BroadcastTarget.Key.class)
public class BroadcastTarget {
    @Id @Column(length=36) private String jobId;
    @Id private String email;
    @Data @NoArgsConstructor
    public static class Key implements java.io.Serializable {
        private String jobId;
        private String email;
    }
}
