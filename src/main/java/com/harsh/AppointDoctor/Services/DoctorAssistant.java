package com.harsh.AppointDoctor.Services;

import com.harsh.AppointDoctor.Enums.*;
import jakarta.persistence.EntityManager;
import java.time.*;
import java.time.temporal.TemporalAdjusters;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@Service
@RequiredArgsConstructor
public class DoctorAssistant {
    private final DoctorAppointmentService doctors;
    private final DoctorCalendar calendar;
    private final Earnings earnings;
    private final ClinicSchedule schedule;
    private final SlotLockService locks;
    private final Consultations consultations;
    private final PatientCharts charts;
    private final ConsultationLog audit;
    private final EntityManager db;
    private final StringRedisTemplate redis;
    private final Clock clock;

    public enum Task { COUNT, SLOTS, MISSING, CANCELLED, OVERDUE, WEEK, BLOCK, CONFIRM,
                       HISTORY, NOTES, INSTRUCTIONS, FOLLOWUP, REPORT }
    public record Request(Task task, String day, LocalTime start, LocalTime end,
                          UUID confirmation, UUID visit, UUID report) {}
    public record Window(LocalDate day, LocalTime start, LocalTime end) {
        void validate(Clock clock) {
            if(day==null || start==null || end==null || !end.isAfter(start)
                    || !day.atTime(start).isAfter(LocalDateTime.now(clock))
                    || start.getSecond()!=0 || end.getSecond()!=0 || start.getNano()!=0 || end.getNano()!=0)
                throw new ResponseStatusException(BAD_REQUEST);
        }
    }

    private LocalDate date(String value,LocalDate today) {
        if(value==null || "today".equals(value)) return today;
        if("tomorrow".equals(value)) return today.plusDays(1);
        try {
            if(value.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) return LocalDate.parse(value);
            return today.with(TemporalAdjusters.nextOrSame(DayOfWeek.valueOf(value.toUpperCase(Locale.ROOT))));
        } catch (RuntimeException e) { throw new ResponseStatusException(BAD_REQUEST); }
    }

    private static boolean active(DoctorWorkspace.Visit v) {
        return (v.status()==AppointmentStatus.BOOKED || v.status()==AppointmentStatus.RESCHEDULED)
                && !v.pending() && v.phase()!=ConsultationStatus.NO_SHOW;
    }

    private String key(String doctor,UUID token) { return "assistant:block:"+doctor+":"+token; }

    public Object run(Authentication actor,Request r) {
        String doctor=doctors.extractDoctorId(actor);
        if(r.task()==null) throw new ResponseStatusException(BAD_REQUEST);
        LocalDate today=LocalDate.now(clock);
        LocalDate day=date(r.day(),today);
        switch(r.task()) {
            case CONFIRM -> {
                if(r.confirmation()==null) throw new ResponseStatusException(BAD_REQUEST);
                String saved=redis.opsForValue().getAndDelete(key(doctor,r.confirmation()));
                if(saved==null) throw new ResponseStatusException(CONFLICT);
                var fields=saved.split("[|]");
                Window w=new Window(LocalDate.parse(fields[0]),LocalTime.parse(fields[1]),LocalTime.parse(fields[2]));
                w.validate(clock);
                schedule.add(doctor,new ClinicSchedule.Rule(null,ClinicSchedule.Kind.TEMPORARY,
                        w.day(),w.day(),w.start(),w.end(),Set.of()));
                return Map.of("blocked",w);
            }
            case WEEK -> {
                var s=earnings.report(actor,today,Earnings.Period.WEEK);
                return Map.of("range",s.range(),"online",s.online(),"cash",s.cash(),"refunds",s.refunds(),"net",s.net());
            }
            case OVERDUE -> {
                var rows=db.createQuery("""
                    select b.fullName,f.dueDate from FollowUp f, AppointmentBooking b
                    where b.appointmentId=f.sourceId and b.slot.doctor.doctorId=:doctor
                    and b.status='COMPLETED' and f.bookingId is null and f.dueDate<:today
                    order by f.dueDate,b.appointmentId
                    """,Object[].class).setParameter("doctor",doctor).setParameter("today",today)
                    .setMaxResults(51).getResultList();
                return Map.of("today",today,"more",rows.size()>50,"rows",rows.stream().limit(50).toList());
            }
            case HISTORY, NOTES, INSTRUCTIONS, FOLLOWUP, REPORT -> {
                return clinical(actor,doctor,r);
            }
            case CANCELLED -> day=today.withDayOfMonth(1);
            default -> { }
        }
        var board=calendar.range(actor,day,r.task()==Task.CANCELLED?day.lengthOfMonth():1);
        if(r.task()==Task.BLOCK) {
            var w=new Window(day,r.start(),r.end());
            w.validate(clock);
            UUID token=UUID.randomUUID();
            redis.opsForValue().set(key(doctor,token),day+"|"+w.start()+"|"+w.end(),Duration.ofMinutes(2));
            return Map.of("preview",w,"confirmation",token,"zone",board.zone());
        }
        if(r.task()==Task.SLOTS) {
            var options=board.slots().stream().filter(s->!s.unavailable()).map(DoctorCalendar.Opening::time).toList();
            var held=locks.heldTimes(doctor,day,options);
            return Map.of("day",day,"times",options.stream().filter(t->!held.contains(t)).toList(),"zone",board.zone());
        }
        var selected=board.visits().stream().filter(v->switch(r.task()) {
            case CANCELLED -> v.status()==AppointmentStatus.CANCELLED;
            case MISSING -> active(v) && v.arrival()==null && v.started()==null && v.phase()==ConsultationStatus.SCHEDULED;
            case COUNT -> active(v) || v.status()==AppointmentStatus.COMPLETED;
            default -> throw new ResponseStatusException(BAD_REQUEST);
        }).toList();
        if(r.task()==Task.COUNT) return Map.of("day",day,"count",selected.size());
        return Map.of("day",day,"count",selected.size(),"rows",selected.stream().limit(50)
                .map(v->List.of(Objects.toString(v.name(),"Patient"),v.date(),v.time())).toList());
    }

    // Never send contact information, signatures, private notes or raw entities to the model.
    private record Context(long started,String complaint,String findings,String diagnosis,String plan,String instructions) {}
    private Context context(Consultations.Workspace w) {
        var f=w.history().isEmpty()?w.draft():w.history().getLast().form();
        return f==null?null:new Context(w.started(),f.complaint(),f.findings(),f.diagnosis(),f.treatment(),f.instructions());
    }

    private Object clinical(Authentication actor,String doctor,Request r) {
        if(r.visit()==null) throw new ResponseStatusException(BAD_REQUEST);
        var current=consultations.open(r.visit(),actor);
        audit.write(r.visit(),actor.getName(),"AI_"+r.task().name());
        if(r.task()==Task.REPORT) {
            if(r.report()==null || current.patientId()==null) throw new ResponseStatusException(BAD_REQUEST);
            var file=charts.download(actor,current.patientId(),r.report().toString());
            if(!"pdf".equals(file.type())) throw new ResponseStatusException(UNSUPPORTED_MEDIA_TYPE);
            try(var pdf=org.apache.pdfbox.Loader.loadPDF(file.bytes())) {
                if(pdf.getNumberOfPages()>12) throw new ResponseStatusException(PAYLOAD_TOO_LARGE);
                var text=new org.apache.pdfbox.text.PDFTextStripper().getText(pdf).strip();
                if(text.isBlank()) throw new ResponseStatusException(UNSUPPORTED_MEDIA_TYPE);
                if(text.length()>12000) throw new ResponseStatusException(PAYLOAD_TOO_LARGE);
                return Map.of("text",text);
            } catch(java.io.IOException ex) {throw new ResponseStatusException(UNSUPPORTED_MEDIA_TYPE);}
        }
        List<Context> records=new ArrayList<>();
        if(context(current)!=null) records.add(context(current));
        if(r.task()==Task.HISTORY && current.patientId()!=null) {
            var previous=db.createQuery("""
                select distinct a.appointmentId,a.consultationStartedAt from AppointmentBooking a, SignedConsultation s
                where s.visitId=a.appointmentId and a.slot.doctor.doctorId=:doctor and a.patientIdentityId=:patient
                and a.status='COMPLETED' and a.consultationStartedAt<:start order by a.consultationStartedAt desc
                """,Object[].class).setParameter("doctor",doctor).setParameter("patient",current.patientId())
                .setParameter("start",current.started()).setMaxResults(5).getResultList();
            for(var row:previous) records.add(context(consultations.open((UUID)row[0],actor)));
        }
        return Map.of("records",records);
    }
}
