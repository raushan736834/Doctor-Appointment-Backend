package com.harsh.AppointDoctor.Services;

import com.harsh.AppointDoctor.Enums.*;
import com.harsh.AppointDoctor.Repo.AppointmentBookingRepo;
import com.harsh.AppointDoctor.Repo.DoctorOnboardingRepo.DoctorRepo;
import jakarta.persistence.EntityManager;
import java.time.*;
import com.harsh.AppointDoctor.Models.AppointmentBooking;
import static com.harsh.AppointDoctor.Enums.ConsultationStatus.SCHEDULED;
import static com.harsh.AppointDoctor.Enums.ConsultationStatus.CHECKED_IN;
import static com.harsh.AppointDoctor.Enums.ConsultationStatus.WAITING;
import static com.harsh.AppointDoctor.Enums.ConsultationStatus.CALLED;
import static com.harsh.AppointDoctor.Enums.ConsultationStatus.SKIPPED;
import static com.harsh.AppointDoctor.Enums.ConsultationStatus.NO_SHOW;
import static com.harsh.AppointDoctor.Enums.ConsultationStatus.IN_CONSULTATION;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;
import static com.harsh.AppointDoctor.Enums.AppointmentStatus.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly=true)
public class DoctorWorkspace {
    private final EntityManager db;
    private final Attendance attendance;
    private final Clock clock;
    private final PatientIdentities identities;
    private final NotificationService notifications;
    private final DoctorAppointmentService appointments;
    private final AppointmentBookingRepo bookings;
    private final DoctorRepo doctors;

    public record Visit(UUID id,String name,LocalDate date,LocalTime time,String slotId,AppointmentStatus status,
                        String method,Long arrival,Long started,Long completed,boolean pending,ConsultationStatus phase,Integer token,Long rescheduleUntil,boolean inPersonWalkIn) {}
    public record Day(LocalDate date,long total,long completed,long cancelled,long arrivals) {}
    public record CollectionsSummary(long captured,long refunded,long unresolved) {}
    public record Board(LocalDate today,LocalTime now,String zone,LocalDate date,List<Visit> visits,
                        List<LocalTime> available,List<Day> days,CollectionsSummary money,LocalDate activeDay,boolean paused,int graceMinutes) {}
    public record Page<T>(List<T> rows,boolean more) {}
    public record Review(int stars,String comment,LocalDateTime date) {}
    public enum Action { CHECK_IN, ENQUEUE, START, COMPLETE, SKIP, RETURN, NO_SHOW_VISIT }
    public record Transition(String slotId,ConsultationStatus phase) {
        public Transition(String slotId){this(slotId,null);}
    }

    static final String VISITS="""
        select a.appointmentId,a.fullName,s.slotDate,s.slotTime,s.slotId,a.status,a.selectedPayment,
               a.checkedInAt,a.consultationStartedAt,a.completedAt,a.pendingCancellationEvent,a.consultationStatus,a.queueToken,
               case when a.email like 'walk-in:%' and a.email not like '%@%' then true else false end
        from AppointmentBooking a join a.slot s
        where s.doctor.doctorId=:doctor and a.status <> 'PAYMENT_PENDING'
        """;
    static Visit visit(Object[] r,Clock clock) {
        return new Visit((UUID)r[0],(String)r[1],(LocalDate)r[2],(LocalTime)r[3],(String)r[4],
                (AppointmentStatus)r[5],(String)r[6],(Long)r[7],(Long)r[8],(Long)r[9],r[10]!=null,(ConsultationStatus)r[11],(Integer)r[12],
                DoctorRescheduling.deadline((LocalDate)r[2],(LocalTime)r[3],clock),(Boolean)r[13]);
    }

    public Board overview(Authentication actor,LocalDate requested,int days) {
        String doctor=appointments.extractDoctorId(actor);
        if(!Set.of(7,14,30).contains(days))throw new ResponseStatusException(BAD_REQUEST);
        var current=ZonedDateTime.now(clock);
        var today=current.toLocalDate();
        var day=requested==null?today:requested;
        if(day.isBefore(today.minusYears(5))||day.isAfter(today.plusYears(2)))throw new ResponseStatusException(BAD_REQUEST);
        var visits=db.createQuery(VISITS+" and s.slotDate=:date order by s.slotTime,a.appointmentId",Object[].class)
                .setParameter("doctor",doctor).setParameter("date",day).getResultList().stream().map(r->DoctorWorkspace.visit(r,clock)).toList();
        var available=db.createQuery("""
            select s.slotTime from AppointmentSlot s where s.doctor.doctorId=:doctor
            and s.slotDate=:day and s.status='AVAILABLE' and s.closedBySchedule=false and s.atCapacity=false and
            (s.slotDate>:today or (s.slotDate=:today and s.slotTime>:time)) order by s.slotTime
            """,LocalTime.class).setParameter("doctor",doctor).setParameter("day",day)
            .setParameter("today",today).setParameter("time",current.toLocalTime()).getResultList();
        var from=day.minusDays(days-1);
        Map<LocalDate,Day> series=new TreeMap<>();
        from.datesUntil(day.plusDays(1)).forEach(d->series.put(d,new Day(d,0,0,0,0)));
        for(var r:db.createQuery("""
            select s.slotDate,count(a),sum(case when a.status='COMPLETED' then 1 else 0 end),
            sum(case when a.status='CANCELLED' then 1 else 0 end),count(a.checkedInAt)
            from AppointmentBooking a join a.slot s
            where s.doctor.doctorId=:doctor and s.slotDate between :start and :end
            and a.status<>'PAYMENT_PENDING' group by s.slotDate
            """,Object[].class).setParameter("doctor",doctor).setParameter("start",from).setParameter("end",day).getResultList()){
            var d=(LocalDate)r[0];
            series.put(d,new Day(d,(long)r[1],(long)r[2],(long)r[3],(long)r[4]));
        }
        // Use the original captures for the selected period and each capture's current refund state.
        var amounts=db.createQuery("""
            select coalesce(sum(p.amountPaise),0),
            coalesce(sum(case when p.refundStatus='COMPLETED' then p.amountPaise else 0 end),0),
            coalesce(sum(case when p.refundStatus<>'COMPLETED' and
                (p.reviewReason is not null or p.refundStatus<>'NOT_REQUIRED') then p.amountPaise else 0 end),0)
            from Payment p join p.appointmentBooking b where b.slot.doctor.doctorId=:doctor
            and p.paymentId is not null and p.capturedAtMs>=:start and p.capturedAtMs<:end
            """,Object[].class).setParameter("doctor",doctor)
            .setParameter("start",from.atStartOfDay(clock.getZone()).toInstant().toEpochMilli())
            .setParameter("end",day.plusDays(1).atStartOfDay(clock.getZone()).toInstant().toEpochMilli()).getSingleResult();
        var activeDay=db.createQuery("""
            select a.slot.slotDate from AppointmentBooking a where a.slot.doctor.doctorId=:doctor
            and a.consultationStartedAt is not null and a.status in ('BOOKED','RESCHEDULED')
            """,LocalDate.class).setParameter("doctor",doctor).setMaxResults(1).getResultList();
        return new Board(today,current.toLocalTime(),clock.getZone().getId(),day,visits,available,List.copyOf(series.values()),
                new CollectionsSummary((long)amounts[0],(long)amounts[1],(long)amounts[2]),activeDay.isEmpty()?null:activeDay.getFirst(),
                db.createQuery("select count(d) from Doctor d where d.doctorId=:id and d.pausedOn=:day",Long.class)
                  .setParameter("id",doctor).setParameter("day",day).getSingleResult()>0,attendance.graceMinutes());
    }

    private int offset(int page){
        if(page<0||page>100000)throw new ResponseStatusException(BAD_REQUEST);
        return page*20;
    }
    public Page<Visit> patients(Authentication actor,String text,int page,boolean signedOnly){
        if(text.length()>100)throw new ResponseStatusException(BAD_REQUEST);
        String signedFilter = signedOnly ? """
                and a.status = 'COMPLETED' and a.completedAt is not null
                and exists (select c.id from SignedConsultation c where c.visitId = a.appointmentId)
                """ : "";
        var rows=db.createQuery(VISITS + signedFilter + """
                and locate(lower(:term),lower(coalesce(a.fullName,'')))>0
                order by s.slotDate desc,s.slotTime desc,a.appointmentId
                """,Object[].class).setParameter("doctor",appointments.extractDoctorId(actor))
                .setParameter("term",text.strip()).setFirstResult(offset(page)).setMaxResults(21).getResultList();
        return new Page<>(rows.stream().limit(20).map(r->DoctorWorkspace.visit(r,clock)).toList(),rows.size()>20);
    }
    public Page<Review> reviews(Authentication actor,int page){
        var rows=db.createQuery("""
                select r.rating,r.review,r.createdAt from DoctorRating r where r.doctor.doctorId=:doctor
                order by r.createdAt desc,r.id
                """,Object[].class).setParameter("doctor",appointments.extractDoctorId(actor))
                .setFirstResult(offset(page)).setMaxResults(21).getResultList();
        return new Page<>(rows.stream().limit(20).map(r->new Review((int)r[0],(String)r[1],(LocalDateTime)r[2])).toList(),rows.size()>20);
    }

    private void require(boolean condition){
        if(!condition)throw new ResponseStatusException(CONFLICT,"Refresh the schedule");
    }
    private com.harsh.AppointDoctor.Models.DoctorOnboarding.Doctor lock(String doctor){
        var owner=doctors.lockReview(doctor).orElseThrow(()->new ResponseStatusException(NOT_FOUND));
        // Authentication may already have loaded the doctor before the lock was acquired.
        db.refresh(owner,jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
        return owner;
    }

    private void notifyVisit(AppointmentBooking b,String message){
        notifications.sendNotification(b.getEmail(),"Clinic queue",message,b.getStatus(),b.getAppointmentId().toString());
    }

    public enum Control { PAUSE, RESUME, CALL_NEXT, DELAY }
    public record Command(LocalDate day,Integer minutes) {}

    @Transactional
    public UUID control(Authentication actor, Control control, Command cmd){
        return controlFor(appointments.extractDoctorId(actor),control,cmd);
    }

    UUID controlFor(String id, Control control, Command cmd){
        var doctor=lock(id);
        var today=LocalDate.now(clock);
        require(today.equals(cmd.day()));
        boolean paused=today.equals(doctor.getPausedOn());
        if(control==Control.PAUSE || control==Control.RESUME){
            require(paused==(control==Control.RESUME));
            doctor.setPausedOn(paused?null:today);
            return null;
        }
        var waiting=db.createQuery("""
            select a from AppointmentBooking a join a.slot s where s.doctor.doctorId=:id
            and s.slotDate=:day and s.status='BOOKED' and a.status in ('BOOKED','RESCHEDULED')
            and a.pendingCancellationEvent is null and a.consultationStatus in ('WAITING','CHECKED_IN')
            order by a.checkedInAt,s.slotTime,a.appointmentId
            """,AppointmentBooking.class).setParameter("id",id).setParameter("day",today)
            .setLockMode(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE).getResultList();
        require(!waiting.isEmpty());
        if(control==Control.DELAY){
            require(cmd.minutes()!=null && cmd.minutes()>0 && cmd.minutes()<=180);
            for(var b:waiting)notifyVisit(b,"The clinic is running about "+cmd.minutes()+" minutes late.");
            return null;
        }
        require(!paused);
        free(id,today);
        var time=LocalTime.now(clock);
        var next=waiting.stream().filter(b->!b.getSlot().getSlotTime().isAfter(time))
                .findFirst().orElseThrow(()->new ResponseStatusException(CONFLICT));
        next.setConsultationStatus(CALLED);
        notifyVisit(next,"It is your turn. Please proceed to the consultation room.");
        return next.getAppointmentId();
    }

    private void free(String id,LocalDate day){
        require(db.createQuery("""
            select a.appointmentId from AppointmentBooking a where a.slot.doctor.doctorId=:id
            and a.status in ('BOOKED','RESCHEDULED') and (a.consultationStartedAt is not null
            or (a.consultationStatus='CALLED' and a.slot.slotDate=:day))
            """,UUID.class).setParameter("id",id).setParameter("day",day).setMaxResults(1)
            .setLockMode(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE).getResultList().isEmpty());
    }

    @Transactional
    public void progress(Authentication actor,UUID id,Action action,Transition expected){
        progressFor(actor.getName(),appointments.extractDoctorId(actor),id,action,expected);
    }

    void progressFor(String actor,String doctor,UUID id,Action action,Transition expected){
        var owner=lock(doctor);
        var b=bookings.lockById(id).orElseThrow(()->new ResponseStatusException(NOT_FOUND));
        var s=b.getSlot();
        if(!doctor.equals(s.getDoctor().getDoctorId()))throw new ResponseStatusException(NOT_FOUND);
        require(s.getSlotId().equals(expected.slotId()) && (b.getStatus()==BOOKED || b.getStatus()==RESCHEDULED)
                && s.getStatus()==SlotStatus.BOOKED && b.getPendingCancellationEvent()==null);
        var now=LocalDateTime.now(clock);
        var today=now.toLocalDate();
        var phase=b.getConsultationStatus();
        if(action==Action.COMPLETE){
            throw new ResponseStatusException(CONFLICT,"Sign the consultation to complete it");
        }
        require(s.getSlotDate().equals(today) && b.getConsultationStartedAt()==null);
        boolean due=!s.getSlotTime().isAfter(now.toLocalTime());
        switch(action){
            case CHECK_IN -> {
                require(phase==SCHEDULED);
                if(!today.equals(owner.getTokenDay())){
                    owner.setTokenDay(today);
                    owner.setLastToken(0);
                }
                owner.setLastToken(owner.getLastToken()+1);
                b.setQueueToken(owner.getLastToken());
                b.setCheckedInAt(clock.millis());
                b.setConsultationStatus(CHECKED_IN);
                notifyVisit(b,"Checked in. Your token is "+b.getQueueToken()+".");
            }
            case ENQUEUE -> { require(phase==CHECKED_IN); b.setConsultationStatus(WAITING); }
            case SKIP -> { require(phase==CALLED || phase==WAITING || phase==CHECKED_IN); b.setConsultationStatus(SKIPPED); }
            case RETURN -> { require(phase==SKIPPED); b.setConsultationStatus(WAITING); }
            case NO_SHOW_VISIT -> {
                var observed=expected.phase()==null?SCHEDULED:expected.phase();
                attendance.apply(actor,b,new Attendance.Change(expected.slotId(),observed,0L),false);
            }
            case START -> {
                require(due && !today.equals(owner.getPausedOn()) && b.getCheckedInAt()!=null);
                if(phase!=CALLED){
                    require(phase==WAITING || phase==CHECKED_IN);
                    free(doctor,today);
                }
                identities.ensureVisitIdentity(b,actor);
                b.setConsultationStatus(IN_CONSULTATION);
                b.setConsultationStartedAt(clock.millis());
            }
            default -> throw new ResponseStatusException(CONFLICT);
        }
    }

    public record Ticket(UUID id,LocalTime time,Integer token,ConsultationStatus phase,boolean paused) {}
    public List<Ticket> mine(String email){
        var today=LocalDate.now(clock);
        return db.createQuery("""
            select b.appointmentId,s.slotTime,b.queueToken,b.consultationStatus,d.pausedOn
            from AppointmentBooking b join b.slot s join s.doctor d
            where b.email=:email and s.slotDate=:today and b.status in ('BOOKED','RESCHEDULED','COMPLETED')
            and b.pendingCancellationEvent is null order by s.slotTime
            """,Object[].class).setParameter("email",email).setParameter("today",today).getResultList()
            .stream().map(r->new Ticket((UUID)r[0],(LocalTime)r[1],(Integer)r[2],(ConsultationStatus)r[3],today.equals(r[4]))).toList();
    }
}
