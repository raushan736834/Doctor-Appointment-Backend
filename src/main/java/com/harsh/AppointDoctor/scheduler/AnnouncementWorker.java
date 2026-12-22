package com.harsh.AppointDoctor.scheduler;

import com.harsh.AppointDoctor.Models.*;
import com.harsh.AppointDoctor.Services.AnnouncementGateway;
import com.harsh.AppointDoctor.Enums.UserAccountStatus;
import jakarta.persistence.*;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
@RequiredArgsConstructor
public class AnnouncementWorker {
    private final EntityManager db;
    private final TransactionTemplate tx;
    private final AnnouncementGateway gateway;
    private record Claim(String email,String channel) {}

    private Claim claim(String id){
        var row=db.find(AnnouncementDelivery.class,id,LockModeType.PESSIMISTIC_WRITE);
        if(row==null || !"READY".equals(row.getState()))return null;
        var n=db.find(Notification.class,row.getNotificationId());
        var pref=n==null?null:db.find(NotificationPreference.class,n.getUserEmail());
        var user=pref==null?null:db.find(Users.class,n.getUserEmail());
        if(user==null || user.getUserStatus()!=UserAccountStatus.ACTIVE || !pref.isAnnouncements()
           || !("EMAIL".equals(row.getChannel())?pref.isEmailAlert():pref.isSmsAlert()&&gateway.smsAvailable())){
            row.setState("SKIPPED");
            return null;
        }
        row.setState("SENDING");
        row.setDueAt(System.currentTimeMillis()+300000);
        return new Claim(n.getUserEmail(),row.getChannel());
    }

    // An SMTP timeout can mean the message was accepted. Do not blindly resend.
    private final java.util.concurrent.atomic.AtomicBoolean running=new java.util.concurrent.atomic.AtomicBoolean();

    @org.springframework.scheduling.annotation.Async
    @Scheduled(fixedDelayString="${notifications.delivery-ms:5000}",initialDelayString="${notifications.delivery-ms:5000}")
    public void schedule(){
        if(!running.compareAndSet(false,true))return;
        try { process(); } finally { running.set(false); }
    }

    public void process(){
        tx.executeWithoutResult(s->db.createQuery("""
            update AnnouncementDelivery d set d.state='UNKNOWN' where d.state='SENDING' and d.dueAt<=:now
            """).setParameter("now",System.currentTimeMillis()).executeUpdate());
        var ids=db.createQuery("select d.id from AnnouncementDelivery d where d.state='READY' order by d.id",String.class)
            .setMaxResults(25).getResultList();
        for(String id:ids){
            var claim=tx.execute(s->claim(id));
            if(claim==null)continue;
            String outcome;
            try {
                gateway.send(claim.channel(),claim.email(),id);
                outcome="SENT";
            } catch(InterruptedException stop){
                Thread.currentThread().interrupt();
                return;
            } catch(Exception failed){outcome="FAILED";}
            final String result=outcome;
            tx.executeWithoutResult(s->db.find(AnnouncementDelivery.class,id,LockModeType.PESSIMISTIC_WRITE).setState(result));
        }
    }
}
