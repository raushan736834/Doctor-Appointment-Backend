package com.harsh.AppointDoctor.Services;

import com.harsh.AppointDoctor.Enums.*;
import com.harsh.AppointDoctor.Models.*;
import com.harsh.AppointDoctor.Repo.AppointmentBookingRepo;
import com.harsh.AppointDoctor.Repo.DoctorOnboardingRepo.DoctorRepo;
import jakarta.persistence.*;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static com.harsh.AppointDoctor.Enums.ConsultationStatus.*;
import static org.springframework.http.HttpStatus.*;

@Service
@RequiredArgsConstructor
public class Attendance {
    private final EntityManager db;
    private final DoctorAppointmentService doctors;
    private final DoctorRepo directory;
    private final AppointmentBookingRepo bookings;
    private final NotificationService notifications;
    private final Clock clock;
    @Value("${clinic.no-show-grace-minutes:15}") private int grace;

    @jakarta.annotation.PostConstruct
    void validate(){if(grace<0||grace>1440)throw new IllegalArgumentException("Grace period must be 0 to 1440 minutes");}
    int graceMinutes(){return grace;}

    public enum Filter { MISSED, REVIEW, CORRECTED }
    public record Change(String slotId,ConsultationStatus phase,Long revision) {}
    public record Item(UUID id,String patient,LocalDate date,LocalTime time,String slotId,
                       ConsultationStatus phase,long revision,String outcome,Long recordedAt,String actor){}
    public record Report(LocalDate today,LocalDate from,LocalDate to,int graceMinutes,long missed,long review,
                         long corrected,List<Item> rows,boolean more){}
    static boolean eligible(ConsultationStatus phase, LocalDateTime scheduled, LocalDateTime now,int minutes){
        return minutes>=0 && !scheduled.plusMinutes(minutes).isAfter(now)
            && (phase==SCHEDULED || phase==CALLED || phase==SKIPPED);
    }
    static ConsultationStatus restore(boolean arrived){return arrived?WAITING:SCHEDULED;}

    private static final String BASE="""
        from AppointmentBooking b join b.slot s
        left join AttendanceEvent e on e.visitId=b.appointmentId
        where s.doctor.doctorId=:doctor and s.slotDate between :start and :end
        and b.status in ('BOOKED','RESCHEDULED') and s.status='BOOKED'
        and b.consultationStartedAt is null and b.pendingCancellationEvent is null
        and (e.id is null or e.id=(select max(x.id) from AttendanceEvent x where x.visitId=b.appointmentId))
        """;
    private static final String REVIEW="""
        and b.consultationStatus in ('SCHEDULED','CALLED','SKIPPED') and e.id is null
        and (s.slotDate<:day or (s.slotDate=:day and s.slotTime<=:time))
        """;
    private <T> TypedQuery<T> query(Class<T> type,String select,String doctor,LocalDate start,LocalDate end,
                                    LocalDateTime cutoff,Filter filter,String order){
        String where=switch(filter){
            case MISSED -> " and b.consultationStatus='NO_SHOW' ";
            case REVIEW -> REVIEW;
            case CORRECTED -> " and e.outcome='CORRECTED' and b.consultationStatus<>'NO_SHOW' ";
        };
        var q=db.createQuery(select+BASE+where+order,type).setParameter("doctor",doctor)
            .setParameter("start",start).setParameter("end",end);
        if(filter==Filter.REVIEW)q.setParameter("day",cutoff.toLocalDate()).setParameter("time",cutoff.toLocalTime());
        return q;
    }

    @Transactional(readOnly=true)
    public Report report(Authentication actor,LocalDate from,LocalDate to,Filter filter,int page){
        String doctor=doctors.extractDoctorId(actor);
        var now=LocalDateTime.now(clock);
        LocalDate end=to==null?now.toLocalDate():to;
        LocalDate start=from==null?end.minusDays(29):from;
        if(page<0||page>100000||end.isAfter(now.toLocalDate())||start.isAfter(end)||
            start.isBefore(end.minusDays(30))||start.isBefore(now.toLocalDate().minusYears(5)))
            throw new ResponseStatusException(BAD_REQUEST);
        var cutoff=now.minusMinutes(grace);
        var counts=new EnumMap<Filter,Long>(Filter.class);
        for(var f:Filter.values())counts.put(f,query(Long.class,"select count(b) ",doctor,start,end,cutoff,f,"").getSingleResult());
        var rows=query(Object[].class,"select b.appointmentId,b.fullName,s.slotDate,s.slotTime,s.slotId,b.consultationStatus,e ",
            doctor,start,end,cutoff,filter," order by s.slotDate desc,s.slotTime desc,b.appointmentId")
            .setFirstResult(page*20).setMaxResults(21).getResultList();
        return new Report(now.toLocalDate(),start,end,grace,counts.get(Filter.MISSED),counts.get(Filter.REVIEW),
            counts.get(Filter.CORRECTED),rows.stream().limit(20).map(r->{
                AttendanceEvent e=(AttendanceEvent)r[6];
                return new Item((UUID)r[0],(String)r[1],(LocalDate)r[2],(LocalTime)r[3],(String)r[4],
                    (ConsultationStatus)r[5],e==null?0L:e.id,e==null?null:e.outcome,e==null?null:e.recordedAt,e==null?null:e.actor);
            }).toList(),rows.size()>20);
    }

    @Transactional
    public void change(Authentication actor,UUID id,Change input,boolean correct){
        String doctor=doctors.extractDoctorId(actor);
        directory.lockReview(doctor).orElseThrow(()->new ResponseStatusException(NOT_FOUND));
        var b=bookings.lockById(id).orElseThrow(()->new ResponseStatusException(NOT_FOUND));
        if(!doctor.equals(b.getSlot().getDoctor().getDoctorId()))throw new ResponseStatusException(NOT_FOUND);
        if(input.revision()==null)throw new ResponseStatusException(BAD_REQUEST);
        apply(actor.getName(),b,input,correct);
    }

    // Caller holds doctor and booking locks. No financial or slot changes.
    void apply(String actor,AppointmentBooking b,Change input,boolean correct){
        var s=b.getSlot();
        var now=LocalDateTime.now(clock);
        var phase=b.getConsultationStatus();
        if(!s.getSlotId().equals(input.slotId()) || phase!=input.phase() || s.getStatus()!=SlotStatus.BOOKED
            || b.getPendingCancellationEvent()!=null || b.getConsultationStartedAt()!=null || b.getCompletedAt()!=null
            || (b.getStatus()!=AppointmentStatus.BOOKED && b.getStatus()!=AppointmentStatus.RESCHEDULED))
            throw new ResponseStatusException(CONFLICT);
        var previous=db.createQuery("from AttendanceEvent e where e.visitId=:id order by e.id desc",AttendanceEvent.class)
            .setParameter("id",b.getAppointmentId()).setMaxResults(1).setLockMode(LockModeType.PESSIMISTIC_WRITE)
            .getResultList();
        long revision=previous.isEmpty()?0L:previous.get(0).id;
        if(!Objects.equals(input.revision(),revision))throw new ResponseStatusException(CONFLICT);
        var event=new AttendanceEvent();
        event.visitId=b.getAppointmentId();event.doctorId=s.getDoctor().getDoctorId();event.actor=actor;
        event.recordedAt=clock.millis();event.previousPhase=phase.name();
        if(correct){
            if(phase!=NO_SHOW)throw new ResponseStatusException(CONFLICT);
            event.outcome="CORRECTED";
            b.setConsultationStatus(restore(b.getCheckedInAt()!=null));
        }else{
            if(!eligible(phase,s.getSlotDate().atTime(s.getSlotTime()),now,grace))
                throw new ResponseStatusException(CONFLICT);
            event.outcome=b.getCheckedInAt()==null?"DID_NOT_ARRIVE":"LEFT_BEFORE_VISIT";
            b.setConsultationStatus(NO_SHOW);
        }
        db.persist(event);
        notifications.sendNotification(b.getEmail(),"Appointment attendance",
            "Visit on "+s.getSlotDate()+" at "+s.getSlotTime()+ (correct?
            " was corrected. The no-show flag was removed.":" was marked as missed. Contact the clinic if this is incorrect."),
            b.getStatus(),event.visitId.toString());
    }
}
