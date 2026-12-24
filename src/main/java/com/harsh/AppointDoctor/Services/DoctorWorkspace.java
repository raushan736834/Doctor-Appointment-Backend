package com.harsh.AppointDoctor.Services;

import com.harsh.AppointDoctor.Enums.*;
import com.harsh.AppointDoctor.Repo.AppointmentBookingRepo;
import com.harsh.AppointDoctor.Repo.DoctorOnboardingRepo.DoctorRepo;
import jakarta.persistence.EntityManager;
import java.time.*;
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
    private final Clock clock;
    private final DoctorAppointmentService appointments;
    private final AppointmentBookingRepo bookings;
    private final DoctorRepo doctors;

    public record Visit(UUID id,String name,LocalDate date,LocalTime time,String slotId,AppointmentStatus status,
                        String method,Long arrival,Long started,Long completed,boolean pending) {}
    public record Day(LocalDate date,long total,long completed,long cancelled,long arrivals) {}
    public record CollectionsSummary(long captured,long refunded,long unresolved) {}
    public record Board(LocalDate today,LocalTime now,String zone,LocalDate date,List<Visit> visits,
                        List<LocalTime> available,List<Day> days,CollectionsSummary money,LocalDate activeDay) {}
    public record Page<T>(List<T> rows,boolean more) {}
    public record Review(int stars,String comment,LocalDateTime date) {}
    public enum Action { CHECK_IN, START, COMPLETE }
    public record Transition(String slotId) {}

    private static final String VISITS="""
        select a.appointmentId,a.fullName,s.slotDate,s.slotTime,s.slotId,a.status,a.selectedPayment,
               a.checkedInAt,a.consultationStartedAt,a.completedAt,a.pendingCancellationEvent
        from AppointmentBooking a join a.slot s
        where s.doctor.doctorId=:doctor and a.status <> 'PAYMENT_PENDING'
        """;
    private Visit visit(Object[] r) {
        return new Visit((UUID)r[0],(String)r[1],(LocalDate)r[2],(LocalTime)r[3],(String)r[4],
                (AppointmentStatus)r[5],(String)r[6],(Long)r[7],(Long)r[8],(Long)r[9],r[10]!=null);
    }

    public Board overview(Authentication actor,LocalDate requested,int days) {
        String doctor=appointments.extractDoctorId(actor);
        if(!Set.of(7,14,30).contains(days))throw new ResponseStatusException(BAD_REQUEST);
        var current=ZonedDateTime.now(clock);
        var today=current.toLocalDate();
        var day=requested==null?today:requested;
        if(day.isBefore(today.minusYears(5))||day.isAfter(today.plusYears(2)))throw new ResponseStatusException(BAD_REQUEST);
        var visits=db.createQuery(VISITS+" and s.slotDate=:date order by s.slotTime,a.appointmentId",Object[].class)
                .setParameter("doctor",doctor).setParameter("date",day).getResultList().stream().map(this::visit).toList();
        var available=db.createQuery("""
            select s.slotTime from AppointmentSlot s where s.doctor.doctorId=:doctor
            and s.slotDate=:day and s.status='AVAILABLE' and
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
                new CollectionsSummary((long)amounts[0],(long)amounts[1],(long)amounts[2]),activeDay.isEmpty()?null:activeDay.getFirst());
    }

    private int offset(int page){
        if(page<0||page>100000)throw new ResponseStatusException(BAD_REQUEST);
        return page*20;
    }
    public Page<Visit> patients(Authentication actor,String text,int page){
        if(text.length()>100)throw new ResponseStatusException(BAD_REQUEST);
        var rows=db.createQuery(VISITS+"""
                and locate(lower(:term),lower(coalesce(a.fullName,'')))>0
                order by s.slotDate desc,s.slotTime desc,a.appointmentId
                """,Object[].class).setParameter("doctor",appointments.extractDoctorId(actor))
                .setParameter("term",text.strip()).setFirstResult(offset(page)).setMaxResults(21).getResultList();
        return new Page<>(rows.stream().limit(20).map(this::visit).toList(),rows.size()>20);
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
    @Transactional
    public void progress(Authentication actor,UUID id,Action action,Transition expected){
        String doctor=appointments.extractDoctorId(actor);
        // Serialize starts for this doctor across browser tabs and application instances.
        if(action==Action.START)doctors.lockReview(doctor).orElseThrow(()->new ResponseStatusException(NOT_FOUND));
        var b=bookings.lockById(id).orElseThrow(()->new ResponseStatusException(NOT_FOUND));
        var s=b.getSlot();
        if(!doctor.equals(s.getDoctor().getDoctorId()))throw new ResponseStatusException(NOT_FOUND);
        require(s.getSlotId().equals(expected.slotId()) && (b.getStatus()==BOOKED || b.getStatus()==RESCHEDULED)
                && s.getStatus()==SlotStatus.BOOKED && b.getPendingCancellationEvent()==null);
        var now=LocalDateTime.now(clock);
        if(action==Action.COMPLETE){
            require(b.getConsultationStartedAt()!=null);
            appointments.markAppointmentAsComplete(id,actor);
            return;
        }
        require(s.getSlotDate().equals(now.toLocalDate()) && b.getConsultationStartedAt()==null);
        if(action==Action.CHECK_IN){
            require(b.getCheckedInAt()==null);
            b.setCheckedInAt(clock.millis());
            return;
        }
        require(b.getCheckedInAt()!=null && !s.getSlotTime().isAfter(now.toLocalTime()));
        require(db.createQuery("""
            select a.appointmentId from AppointmentBooking a where a.slot.doctor.doctorId=:doctor
            and a.consultationStartedAt is not null and a.status in ('BOOKED','RESCHEDULED')
            """,UUID.class).setParameter("doctor",doctor).setMaxResults(1)
            .setLockMode(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE).getResultList().isEmpty());
        b.setConsultationStartedAt(clock.millis());
    }
}
