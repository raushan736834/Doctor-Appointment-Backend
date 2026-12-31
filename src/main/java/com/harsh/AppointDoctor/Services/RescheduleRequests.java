package com.harsh.AppointDoctor.Services;

import com.harsh.AppointDoctor.Enums.*;
import com.harsh.AppointDoctor.Models.*;
import com.harsh.AppointDoctor.Repo.AppointmentSlotRepo;
import jakarta.persistence.*;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@Service
@RequiredArgsConstructor
public class RescheduleRequests {
    private final EntityManager db;
    private final Clock clock;
    private final AppointmentSlotRepo slots;
    private final SlotLockService holds;
    private final NotificationService notifications;
    private final ClinicSchedule schedule;

    public record Offer(String id, UUID bookingId, String doctor, String patient, LocalDateTime originalTime,
                        LocalDateTime proposedTime, long expiresAt, String zone, String requesterRole) {}

    private LocalDateTime time(AppointmentSlot s){return s.getSlotDate().atTime(s.getSlotTime());}
    // All changes lock the appointment before locking an offer for that appointment.
    void supersede(UUID bookingId){
        db.createQuery("""
            update VisitChangeRequest r set r.decision='SUPERSEDED',r.decidedAt=:now
            where r.bookingId=:booking and r.decision='PENDING'
            """).setParameter("now",clock.millis()).setParameter("booking",bookingId).executeUpdate();
    }

    public String propose(AppointmentBooking b,String target,String actor,String role){
        var source=b.getSlot();
        RescheduleError.checkSource(b,clock);
        if ("DOCTOR".equals(role) && DoctorRescheduling.deadline(source.getSlotDate(),source.getSlotTime(),clock)==null)
            throw RescheduleError.RESCHEDULE_CUTOFF_PASSED.conflict();
        if(target==null)throw RescheduleError.TARGET_SLOT_UNAVAILABLE.conflict();
        if(target.equals(source.getSlotId()))throw RescheduleError.TARGET_SLOT_UNCHANGED.conflict();
        var next=slots.lockById(target).orElseThrow(RescheduleError.TARGET_SLOT_UNAVAILABLE::conflict);
        schedule.refresh(next);
        var doctor=source.getDoctor().getDoctorId();
        RescheduleError.checkTarget(b,next,clock);
        String key="proposal:"+UUID.randomUUID();
        if(!holds.lockSlot(doctor,next.getSlotDate(),next.getSlotTime(),key))throw RescheduleError.TARGET_SLOT_LOCKED.conflict();
        holds.releaseTemporaryHold(next,key);
        var pending=db.createQuery("""
            from VisitChangeRequest r where r.bookingId=:id and r.decision='PENDING'
            """,VisitChangeRequest.class).setParameter("id",b.getAppointmentId())
            .setLockMode(LockModeType.PESSIMISTIC_WRITE).getResultList();
        for(var old:pending){
            if(old.getExpiresAt()>clock.millis()&&old.getOriginalSlot().equals(source.getSlotId())
                &&old.getProposedSlot().equals(target)&&old.getProposedTime().equals(time(next)))return old.getId();
            old.setDecision("SUPERSEDED");old.setDecidedAt(clock.millis());
        }
        var r=new VisitChangeRequest();
        r.setId(UUID.randomUUID().toString());
        r.setBookingId(b.getAppointmentId());
        r.setRequestedBy(actor);
        r.setRequesterRole(role);
        r.setPatientAccount(b.getEmail());
        r.setOriginalSlot(source.getSlotId());
        r.setProposedSlot(target);
        r.setOriginalTime(time(source));
        r.setProposedTime(time(next));
        r.setRequestedAt(clock.millis());
        long first=(time(source).isBefore(time(next))?time(source):time(next)).atZone(clock.getZone()).toInstant().toEpochMilli();
        r.setExpiresAt(Math.min(first,clock.millis()+Duration.ofHours(24).toMillis()));
        r.setDecision("PENDING");
        db.persist(r);
        notifications.sendNotification(b.getEmail(),"New appointment time proposed",
            "Open My Appointments to accept or decline. Your original time remains booked until you accept.",
            b.getStatus(),b.getAppointmentId().toString());
        return r.getId();
    }

    @Transactional(readOnly=true)
    public List<Offer> pending(String email){
        return db.createQuery("""
            select r,b.fullName,d.firstName,d.lastName from VisitChangeRequest r
            join AppointmentBooking b on b.appointmentId=r.bookingId join b.slot s join s.doctor d
            where r.patientAccount=:owner and b.email=:owner and r.decision='PENDING' and r.expiresAt>:now
            and s.slotId=r.originalSlot and b.status in ('BOOKED','RESCHEDULED')
            and b.pendingCancellationEvent is null and b.consultationStartedAt is null order by r.expiresAt
            """,Object[].class).setParameter("owner",email).setParameter("now",clock.millis()).getResultList()
            .stream().map(row->{
                var r=(VisitChangeRequest)row[0];
                String doctor=(Objects.toString(row[2],"")+" "+Objects.toString(row[3],"")).trim();
                return new Offer(r.getId(),r.getBookingId(),doctor,(String)row[1],r.getOriginalTime(),r.getProposedTime(),
                    r.getExpiresAt(),clock.getZone().getId(),r.getRequesterRole());
            }).toList();
    }

    VisitChangeRequest decide(AppointmentBooking b,String id,String owner,boolean accept){
        if(!owner.equals(b.getEmail()))throw new ResponseStatusException(NOT_FOUND);
        var r=db.find(VisitChangeRequest.class,id,LockModeType.PESSIMISTIC_WRITE);
        if(r==null||!r.getBookingId().equals(b.getAppointmentId())||!owner.equals(r.getPatientAccount()))
            throw new ResponseStatusException(NOT_FOUND);
        if("EXPIRED".equals(r.getDecision()))throw RescheduleError.PROPOSAL_EXPIRED.conflict();
        if(!"PENDING".equals(r.getDecision()))throw RescheduleError.PROPOSAL_CLOSED.conflict();
        if(r.getExpiresAt()<=clock.millis())throw RescheduleError.PROPOSAL_EXPIRED.conflict();
        RescheduleError.checkSource(b,clock);
        if(!r.getOriginalSlot().equals(b.getSlot().getSlotId())||!r.getOriginalTime().equals(time(b.getSlot())))
            throw RescheduleError.ORIGINAL_APPOINTMENT_CHANGED.conflict();
        if(accept){
            var target=slots.lockById(r.getProposedSlot()).orElseThrow(RescheduleError.TARGET_SLOT_UNAVAILABLE::conflict);
            schedule.refresh(target);
            if(!time(target).equals(r.getProposedTime()))throw RescheduleError.TARGET_SLOT_UNAVAILABLE.conflict();
            if(r.getExpiresAt()<=clock.millis())throw RescheduleError.PROPOSAL_EXPIRED.conflict();
            RescheduleError.checkTarget(b,target,clock);
        }
        r.setDecision(accept?"ACCEPTED":"DECLINED");
        r.setDecidedBy(owner);
        r.setDecidedAt(clock.millis());
        if(!"RECEPTIONIST".equals(r.getRequesterRole()) && (!accept||"ADMIN".equals(r.getRequesterRole())))
            notifications.sendNotification(r.getRequestedBy(),accept?"Change accepted":"Change declined",
                accept?"The patient accepted the proposed time.":"The patient declined. The original appointment remains booked.",
                b.getStatus(),b.getAppointmentId().toString());
        return r;
    }

    @Scheduled(fixedDelay=60000)
    @Transactional
    public void expire(){
        db.createQuery("""
            update VisitChangeRequest r set r.decision='EXPIRED',r.decidedAt=:now
            where r.decision='PENDING' and r.expiresAt<=:now
            """).setParameter("now",clock.millis()).executeUpdate();
    }
}
