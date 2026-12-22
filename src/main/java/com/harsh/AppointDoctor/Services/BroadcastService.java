package com.harsh.AppointDoctor.Services;

import com.harsh.AppointDoctor.Models.*;
import com.harsh.AppointDoctor.Models.Broadcast.*;
import com.harsh.AppointDoctor.Enums.NotificationType;
import jakarta.persistence.*;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;
import static org.springframework.http.HttpStatus.*;

@Service
@RequiredArgsConstructor
public class BroadcastService {
    private final EntityManager db;
    private final StompNotificationService live;
    @Value("${broadcast.cooldown-seconds:60}") private int cooldown;
    @Value("${broadcast.batch-size:100}") private int batch;
    @Value("${broadcast.max-attempts:5}") private int attempts;
    private static final long PREVIEW_MS=900_000;
    // Only fixed SQL fragments are composed here. An account with both roles is a doctor.
    private static String eligible(Audience group) {
        String doctor="exists (select 1 from user_roles r where r.user_email=u.email and r.role='DOCTOR')";
        String patients="(not "+doctor+" and exists (select 1 from user_roles r where r.user_email=u.email and r.role='USER'))";
        String doctors="("+doctor+" and exists (select 1 from doctor d where d.email=u.email and d.account_status='COMPLETE'))";
        return "not exists (select 1 from notification_preference p where p.email=u.email and p.announcements=false) and "+
            "u.user_status='ACTIVE' and not exists (select 1 from user_roles r where r.user_email=u.email and r.role='ADMIN') and "+
            switch(group){
                case PATIENTS -> patients;
                case DOCTORS -> doctors;
                case ALL -> "("+patients+" or "+doctors+")";
            };
    }

    @Transactional
    public Broadcast preview(String actor,Audience audience,String title,String message) {
        return preview(actor,audience,title,message,null);
    }

    @Transactional
    public Broadcast preview(String actor,Audience audience,String title,String message,Long scheduledAt) {
        if(scheduledAt!=null && scheduledAt<=System.currentTimeMillis())throw new ResponseStatusException(BAD_REQUEST);
        db.find(Users.class,actor,LockModeType.PESSIMISTIC_WRITE);
        var drafts=db.createQuery("select count(b) from Broadcast b where b.actor=:a and b.state=:s and b.createdAt>:t",Long.class)
            .setParameter("a",actor).setParameter("s",State.DRAFT).setParameter("t",System.currentTimeMillis()-PREVIEW_MS).getSingleResult();
        if(drafts>=5) throw new ResponseStatusException(TOO_MANY_REQUESTS);
        var job=new Broadcast();
        job.setId(UUID.randomUUID().toString());
        job.setActor(actor);
        job.setScheduledAt(scheduledAt);
        job.setCreatedAt(System.currentTimeMillis());
        job.setAudience(audience);
        job.setTitle(title.strip());
        job.setMessage(message.strip());
        db.persist(job);
        db.flush();
        int count=db.createNativeQuery("insert into broadcast_target(job_id,email) select :id,u.email from users u where "+eligible(audience))
            .setParameter("id",job.getId()).executeUpdate();
        job.setRecipients(count);
        return job;
    }

    @Transactional
    public Broadcast confirm(String actor,String id) {
        db.find(Users.class,actor,LockModeType.PESSIMISTIC_WRITE);
        var job=db.find(Broadcast.class,id,LockModeType.PESSIMISTIC_WRITE);
        if(job==null || !actor.equals(job.getActor())) throw new ResponseStatusException(NOT_FOUND);
        if(job.getState()!=State.DRAFT) return job;
        long now=System.currentTimeMillis();
        if(job.getCreatedAt()<=now-PREVIEW_MS || job.getRecipients()==0) throw new ResponseStatusException(CONFLICT);
        var recent=db.createQuery("select count(b) from Broadcast b where b.actor=:actor and b.confirmedAt>:since",Long.class)
            .setParameter("actor",actor).setParameter("since",now-1000L*Math.max(0,cooldown)).getSingleResult();
        if(recent>0) throw new ResponseStatusException(TOO_MANY_REQUESTS);
        if(job.getScheduledAt()!=null && job.getScheduledAt()<=now)throw new ResponseStatusException(CONFLICT);
        job.setDueAt(job.getScheduledAt()==null?now:job.getScheduledAt());
        job.setState(State.QUEUED);
        job.setConfirmedAt(now);
        db.persist(new AdminEvent(actor,"BROADCAST_CONFIRMED",id,job.getAudience()+" / "+job.getRecipients()));
        return job;
    }

    public List<Broadcast> history(){
        return db.createQuery("from Broadcast b where b.confirmedAt is not null order by b.confirmedAt desc",Broadcast.class)
            .setMaxResults(20).getResultList();
    }

    public List<Broadcast> pending(){
        return db.createQuery("from Broadcast b where b.state=:s and b.dueAt<=:now order by b.dueAt,b.confirmedAt",Broadcast.class)
            .setParameter("s",State.QUEUED).setParameter("now",System.currentTimeMillis()).setMaxResults(50).getResultList();
    }

    public record Failure(String id,String title,State state,int failures,String reason,Long failedAt,
                          long dueAt,long externalFailures,int stored,int recipients) {}

    public List<Failure> failures(int page){
        if(page<0 || page>1000000)throw new ResponseStatusException(BAD_REQUEST);
        var rows=db.createQuery("""
            select b, (select count(d) from AnnouncementDelivery d where d.jobId=b.id and d.state in ('FAILED','UNKNOWN'))
            from Broadcast b where b.failures>0 or exists
              (select d.id from AnnouncementDelivery d where d.jobId=b.id and d.state in ('FAILED','UNKNOWN'))
            order by b.confirmedAt desc,b.id
            """,Object[].class).setFirstResult(page*20).setMaxResults(20).getResultList();
        return rows.stream().map(row->{
            var b=(Broadcast)row[0];
            return new Failure(b.getId(),b.getTitle(),b.getState(),b.getFailures(),b.getLastFailure(),
                b.getLastFailureAt(),b.getDueAt(),(Long)row[1],b.getStored(),b.getRecipients());
        }).toList();
    }

    // The failed batch has already rolled back. Ignore a stale failure if another node advanced the job.
    @Transactional
    public void recordFailure(Broadcast snapshot){
        var job=db.find(Broadcast.class,snapshot.getId(),LockModeType.PESSIMISTIC_WRITE);
        if(job==null || job.getState()!=State.QUEUED || job.getStored()!=snapshot.getStored()
           || job.getSkipped()!=snapshot.getSkipped() || job.getDueAt()!=snapshot.getDueAt()
           || job.getFailures()!=snapshot.getFailures())return;
        long now=System.currentTimeMillis();
        job.setFailures(job.getFailures()+1);
        job.setLastFailure("INBOX_BATCH_ROLLED_BACK");
        job.setLastFailureAt(now);
        if(job.getFailures()>=Math.clamp(attempts,1,20)){
            job.setState(State.FAILED);
            job.setDueAt(0);
        } else job.setDueAt(now+Math.min(300000L,5000L << Math.min(job.getFailures()-1,6)));
    }

    @Transactional
    public Broadcast resume(String actor,String id){
        var job=db.find(Broadcast.class,id,LockModeType.PESSIMISTIC_WRITE);
        if(job==null)throw new ResponseStatusException(NOT_FOUND);
        if(job.getState()!=State.FAILED)throw new ResponseStatusException(CONFLICT);
        db.persist(new AdminEvent(actor,"BROADCAST_RESUMED",id,"Remaining recipients only"));
        job.setState(State.QUEUED);
        job.setFailures(0);
        job.setDueAt(System.currentTimeMillis());
        return job;
    }

    @Transactional
    public void deliver(String id){
        var job=db.find(Broadcast.class,id,LockModeType.PESSIMISTIC_WRITE);
        if(job==null || job.getState()!=State.QUEUED || job.getDueAt()>System.currentTimeMillis())return;
        var targets=db.createQuery("select t.email from BroadcastTarget t where t.jobId=:id order by t.email",String.class)
            .setParameter("id",id).setMaxResults(Math.clamp(batch,1,500)).getResultList();
        if(targets.isEmpty())throw new IllegalStateException("Missing broadcast targets");
        var eligible=db.createNativeQuery("select u.email from users u where u.email in (:targets) and "+eligible(job.getAudience()),String.class)
            .setParameter("targets",targets).getResultList();
        var preferences=new HashMap<String,NotificationPreference>();
        db.createQuery("from NotificationPreference p where p.email in :emails",NotificationPreference.class)
            .setParameter("emails",targets).getResultList().forEach(p->preferences.put(p.getEmail(),p));
        List<Notification> saved=new ArrayList<>();
        for(Object address:eligible){
            var n=new Notification();
            n.setUserEmail((String)address);
            n.setTitle(job.getTitle());
            n.setMessage(job.getMessage());
            n.setBroadcastId(id);
            n.setType(NotificationType.BROADCAST);
            db.persist(n);
            var pref=preferences.get(n.getUserEmail());
            if(pref!=null && pref.isEmailAlert())db.persist(new AnnouncementDelivery(n,"EMAIL"));
            if(pref!=null && pref.isSmsAlert())db.persist(new AnnouncementDelivery(n,"SMS"));
            saved.add(n);
        }
        db.createQuery("delete from BroadcastTarget t where t.jobId=:id and t.email in :targets")
            .setParameter("id",id).setParameter("targets",targets).executeUpdate();
        job.setFailures(0);
        job.setDueAt(System.currentTimeMillis());
        job.setStored(job.getStored()+saved.size());
        job.setSkipped(job.getSkipped()+targets.size()-saved.size());
        if(job.getStored()+job.getSkipped()==job.getRecipients())job.setState(State.COMPLETE);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization(){
            @Override public void afterCommit(){
                for(var n:saved) live.sendNotificationToUser(n.getUserEmail(),n);
            }
        });
    }

    @Transactional
    public void discard(String actor,String id){
        var job=db.find(Broadcast.class,id,LockModeType.PESSIMISTIC_WRITE);
        if(job==null || !actor.equals(job.getActor())) throw new ResponseStatusException(NOT_FOUND);
        if(job.getState()!=State.DRAFT) throw new ResponseStatusException(CONFLICT);
        removeDraft(job);
    }

    private void removeDraft(Broadcast job){
        db.createQuery("delete from BroadcastTarget t where t.jobId=:id").setParameter("id",job.getId()).executeUpdate();
        db.remove(job);
    }

    @Transactional
    public void expire(){
        long cutoff=System.currentTimeMillis()-PREVIEW_MS;
        var drafts=db.createQuery("from Broadcast b where b.state=:s and b.createdAt<=:cutoff",Broadcast.class)
            .setParameter("s",State.DRAFT).setParameter("cutoff",cutoff).setMaxResults(20)
            .setLockMode(LockModeType.PESSIMISTIC_WRITE).getResultList();
        drafts.forEach(this::removeDraft);
    }
}
