package com.harsh.AppointDoctor.Models;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Getter @Setter
public class NotificationPreference {
    @Id private String email;
    private boolean announcements = true;
    private boolean emailAlert;
    private boolean smsAlert;
}
