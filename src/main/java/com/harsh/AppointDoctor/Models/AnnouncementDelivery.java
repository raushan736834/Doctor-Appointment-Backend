package com.harsh.AppointDoctor.Models;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Getter @Setter @NoArgsConstructor
@Table(uniqueConstraints=@UniqueConstraint(columnNames={"notification_id","channel"}))
public class AnnouncementDelivery {
    @Id @Column(length=64) private String id;
    @Column(name="notification_id") private long notificationId;
    @Column(length=36) private String jobId;
    @Column(length=10) private String channel;
    @Column(length=16) private String state="READY";
    private long dueAt;

    public AnnouncementDelivery(Notification n, String channel) {
        this.channel=channel;
        notificationId=n.getId();
        id=notificationId+"-"+channel;
        jobId=n.getBroadcastId();
    }
}
