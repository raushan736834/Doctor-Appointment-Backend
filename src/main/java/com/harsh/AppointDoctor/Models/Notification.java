package com.harsh.AppointDoctor.Models;

import com.harsh.AppointDoctor.Enums.AppointmentStatus;
import jakarta.persistence.*;
import lombok.Data;

import java.util.Date;

@Entity
@Data
@Table(name = "notifications",uniqueConstraints=@UniqueConstraint(columnNames={"broadcast_id","user_email"}))
public class Notification {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String userEmail;

    @Column(nullable = false)
    private String title;

    @Column(nullable = false, length = 1000)
    private String message;

    @Column(nullable = false)
    @Enumerated(EnumType.ORDINAL)
    private com.harsh.AppointDoctor.Enums.NotificationType type;

    @Column(name="broadcast_id",length=36)
    private String broadcastId;

    @Column(nullable = false)
    private boolean isRead = false;

    public Notification() {
    }

    public Notification(String userEmail, String title, String message, AppointmentStatus type, String appointmentId) {
        this.userEmail = userEmail;
        this.title = title;
        this.type = com.harsh.AppointDoctor.Enums.NotificationType.valueOf(type.name());
        this.message = message;
        this.appointmentId = appointmentId;
    }

    @Column(nullable = false)
    private Date createdAt = new Date();

    @Column
    private String appointmentId;
}
