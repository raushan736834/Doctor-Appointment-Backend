package com.harsh.AppointDoctor.Services;

import com.harsh.AppointDoctor.Models.Notification;
import com.harsh.AppointDoctor.Repo.NotificationRepository;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
@Slf4j
public class StompNotificationService {
    private final SimpMessagingTemplate messaging;
    private final StringRedisTemplate redis;
    private final NotificationRepository inbox;
    private final String node=UUID.randomUUID().toString();
    @Value("${notifications.cluster.enabled:false}") private boolean clustered;
    @Value("${notifications.cluster.channel}") private String channel;

    public void sendNotificationToUser(String email, Notification notification) {
        if(!email.equals(notification.getUserEmail()))return;
        local(notification);
        if(clustered && notification.getId()!=null){
            try { redis.convertAndSend(channel,node+":"+notification.getId()); }
            catch(RuntimeException unavailable){log.warn("Inbox relay unavailable. Refresh to recover.");}
        }
    }

    // Never trust a recipient or a message body from the broker.
    public void receive(String event){
        int split=event.indexOf(':');
        if(split!=36 || node.equals(event.substring(0,split)))return;
        try { inbox.findById(Long.parseLong(event.substring(split+1))).ifPresent(this::local); }
        catch(NumberFormatException ignored){ }
    }

    private void local(Notification notification){
        try { messaging.convertAndSendToUser(notification.getUserEmail(),"/queue/notifications",notification); }
        catch(RuntimeException unavailable){log.warn("Live delivery unavailable. Notification retained in inbox.");}
    }
}
