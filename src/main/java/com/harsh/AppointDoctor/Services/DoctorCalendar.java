package com.harsh.AppointDoctor.Services;

import com.harsh.AppointDoctor.DTOs.AppointmentDTO;
import com.harsh.AppointDoctor.Enums.*;
import com.harsh.AppointDoctor.Models.AppointmentBooking;
import com.harsh.AppointDoctor.Repo.AppointmentBookingRepo;
import jakarta.persistence.EntityManager;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly=true)
public class DoctorCalendar {
    private final EntityManager db;
    private final Attendance attendance;
    private final Clock clock;
    private final DoctorAppointmentService doctors;
    private final AppointmentBookingRepo bookings;
    private final CommonAppointmentService changes;
    private final RescheduleRequests requests;

    public record Opening(String id, LocalDate date, LocalTime time, boolean unavailable){}
    public record CalendarData(LocalDate today, LocalTime now, String zone, boolean paused, LocalDate activeDay,
                               List<DoctorWorkspace.Visit> visits, List<Opening> slots,int graceMinutes){}
    public record Previous(LocalDate date, LocalTime time){}
    public record Details(String phone,String email,String payment,List<Previous> history){}
    public record Change(String slotId,String target,boolean confirmed,String reason){}

    public CalendarData range(Authentication actor,LocalDate start,int days){
        String doctor=doctors.extractDoctorId(actor);
        var now=ZonedDateTime.now(clock);
        var today=now.toLocalDate();
        if(start==null)start=today;
        if(days<1||days>42||start.isBefore(today.minusYears(6))||start.isAfter(today.plusYears(3)))
            throw new ResponseStatusException(BAD_REQUEST);
        var end=start.plusDays(days);
        var visits=db.createQuery(DoctorWorkspace.VISITS+"""
            and s.slotDate>=:start and s.slotDate<:end order by s.slotDate,s.slotTime,a.appointmentId
            """,Object[].class).setParameter("doctor",doctor).setParameter("start",start).setParameter("end",end)
            .getResultList().stream().map(r->DoctorWorkspace.visit(r,clock)).toList();
        var slots=db.createQuery("""
            select s.slotId,s.slotDate,s.slotTime,s.closedBySchedule,s.atCapacity from AppointmentSlot s
            where s.doctor.doctorId=:doctor and s.slotDate>=:start and s.slotDate<:end
            and s.status='AVAILABLE' and (s.slotDate>:today or (s.slotDate=:today and s.slotTime>:time))
            order by s.slotDate,s.slotTime
            """,Object[].class).setParameter("doctor",doctor).setParameter("start",start).setParameter("end",end)
            .setParameter("today",today).setParameter("time",now.toLocalTime()).getResultList().stream()
            .map(r->new Opening((String)r[0],(LocalDate)r[1],(LocalTime)r[2],(boolean)r[3]||(boolean)r[4])).toList();
        var active=db.createQuery("""
            select a.slot.slotDate from AppointmentBooking a where a.slot.doctor.doctorId=:doctor
            and a.consultationStartedAt is not null and a.status in ('BOOKED','RESCHEDULED')
            """,LocalDate.class).setParameter("doctor",doctor).setMaxResults(1).getResultList();
        boolean paused=db.createQuery("select count(d) from Doctor d where d.doctorId=:id and d.pausedOn=:day",Long.class)
            .setParameter("id",doctor).setParameter("day",today).getSingleResult()>0;
        return new CalendarData(today,now.toLocalTime(),now.getZone().getId(),paused,active.isEmpty()?null:active.getFirst(),visits,slots,attendance.graceMinutes());
    }

    private String payment(AppointmentBooking b){
        var p=b.getPayment();
        if(p==null)return "ONLINE".equals(b.getSelectedPayment())?"Unverified":"At clinic · collection untracked";
        if(p.getRefundStatus()!=null&&p.getRefundStatus()!=RefundStatus.NOT_REQUIRED)
            return "Refund "+p.getRefundStatus().name().toLowerCase(Locale.ROOT);
        if(p.getReviewReason()!=null)return "Under review";
        return p.getCapturedAtMs()==null?"Capture unverified":"Paid";
    }

    public Details details(Authentication actor,UUID id){
        var doctor=doctors.extractDoctorId(actor);
        var b=db.createQuery("""
            select a from AppointmentBooking a join fetch a.slot s left join fetch a.payment
            where a.appointmentId=:id and s.doctor.doctorId=:doctor and a.status<>'PAYMENT_PENDING'
            """,AppointmentBooking.class).setParameter("id",id).setParameter("doctor",doctor)
            .getResultStream().findFirst().orElseThrow(()->new ResponseStatusException(NOT_FOUND));
        List<Previous> history=List.of();
        if(b.getPatientIdentityId()!=null && (b.getStatus()==AppointmentStatus.COMPLETED ||
            ((b.getStatus()==AppointmentStatus.BOOKED||b.getStatus()==AppointmentStatus.RESCHEDULED)
              && b.getConsultationStatus()!=ConsultationStatus.NO_SHOW &&
              (b.getConsultationStartedAt()!=null||!b.getSlot().getSlotDate().atTime(b.getSlot().getSlotTime()).isBefore(LocalDateTime.now(clock)))))){
            history=db.createQuery("""
                select s.slotDate,s.slotTime from AppointmentBooking a join a.slot s
                where s.doctor.doctorId=:doctor and a.patientIdentityId=:identity
                and a.status='COMPLETED' and (s.slotDate<:day or (s.slotDate=:day and s.slotTime<:time))
                order by s.slotDate desc,s.slotTime desc
                """,Object[].class).setParameter("doctor",doctor).setParameter("identity",b.getPatientIdentityId())
                .setParameter("day",b.getSlot().getSlotDate()).setParameter("time",b.getSlot().getSlotTime())
                .setMaxResults(5).getResultList().stream().map(r->new Previous((LocalDate)r[0],(LocalTime)r[1])).toList();
        }
        return new Details(b.getPhone(),b.getPatientEmail(),payment(b),history);
    }

    @Transactional
    public String update(Authentication actor,UUID id,String action,Change request){
        var doctor=doctors.extractDoctorId(actor);
        if(!request.confirmed())throw new ResponseStatusException(BAD_REQUEST);
        var b=bookings.lockById(id).orElseThrow(()->new ResponseStatusException(NOT_FOUND));
        var slot=b.getSlot();
        if(!doctor.equals(slot.getDoctor().getDoctorId()))throw new ResponseStatusException(NOT_FOUND);
        if("move".equals(action)){
            if(!slot.getSlotId().equals(request.slotId()))throw RescheduleError.ORIGINAL_APPOINTMENT_CHANGED.conflict();
            RescheduleError.checkSource(b,clock);
        }
        if(!slot.getSlotId().equals(request.slotId())||b.getPendingCancellationEvent()!=null
                ||slot.getStatus()!=SlotStatus.BOOKED||b.getConsultationStartedAt()!=null
                ||!Set.of(AppointmentStatus.BOOKED,AppointmentStatus.RESCHEDULED).contains(b.getStatus())
                ||!slot.getSlotDate().atTime(slot.getSlotTime()).isAfter(LocalDateTime.now(clock)))
            throw new ResponseStatusException(CONFLICT);
        try{
            if("move".equals(action)){
                if(request.target()==null||request.target().isBlank()||request.target().equals(request.slotId()))
                    throw new ResponseStatusException(BAD_REQUEST);
                requests.propose(b,request.target(),actor.getName(),"DOCTOR");
                return "PENDING_PATIENT";
            }
            if(!"cancel".equals(action)||request.reason()==null||request.reason().isBlank()||request.reason().length()>200)
                throw new ResponseStatusException(BAD_REQUEST);
            var dto=new AppointmentDTO();
            dto.setAppointmentId(id);
            dto.setReason(request.reason().strip());
            return changes.cancelAppointment(dto,actor).name();
        }catch(IllegalArgumentException|IllegalStateException ex){
            throw new ResponseStatusException(CONFLICT,"Visit or slot changed");
        }
    }
}
