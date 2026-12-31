package com.harsh.AppointDoctor.Services;

import com.harsh.AppointDoctor.Models.*;
import com.harsh.AppointDoctor.Enums.*;
import com.harsh.AppointDoctor.Repo.AppointmentBookingRepo;
import jakarta.persistence.*;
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
public class PatientCharts {
    private final EntityManager db;
    private final Clock clock;
    private final DoctorAppointmentService doctors;
    private final AppointmentBookingRepo bookings;

    public record Row(String id,String name,LocalDate lastVisit,long visits,LocalDate nextVisit){}
    public record Page(List<Row> rows,boolean more){}
    public record Visit(UUID id,LocalDate day,LocalTime time,AppointmentStatus status,ConsultationStatus phase){}
    public record Entry(String id,UUID visit,String kind,String content,LocalDate followUp,long recordedAt,String fileType){}
    public record Chart(String name,String phone,String email,List<Visit> visits,List<Entry> entries){}
    public enum Kind { ALLERGY, CONSULTATION, PRESCRIPTION, FOLLOW_UP, NOTE, REPORT }
    public record Input(UUID visit,Kind kind,String content,LocalDate followUp){}
    public record FileData(String type,byte[] bytes){}

    private static final String FUTURE="""
        (a.status in ('BOOKED','RESCHEDULED') and a.consultationStatus<>'NO_SHOW'
        and (s.slotDate>:today or (s.slotDate=:today and s.slotTime>=:now)))
        """;
    private static final String AUTHORIZED="""
        from AppointmentBooking a join a.slot s join PatientIdentity p on p.id=a.patientIdentityId and p.ownerEmail=a.email
        where s.doctor.doctorId=:doctor and (a.status='COMPLETED' or
        (a.status in ('BOOKED','RESCHEDULED') and a.consultationStatus<>'NO_SHOW'
        and (a.consultationStartedAt is not null or a.checkedInAt is not null)) or
        """+FUTURE+") ";
    private <T> TypedQuery<T> scoped(String query,Class<T> type,String doctor){
        var now=LocalDateTime.now(clock);
        return db.createQuery(query,type).setParameter("doctor",doctor)
            .setParameter("today",now.toLocalDate()).setParameter("now",now.toLocalTime());
    }
    public Page search(Authentication actor,String term,int page){
        var doctor=doctors.extractDoctorId(actor);
        if(page<0||page>100000||term==null||term.length()>100)throw new ResponseStatusException(BAD_REQUEST);
        var rows=scoped("""
            select p.id,p.displayName,max(case when a.status='COMPLETED' then s.slotDate else null end),
            sum(case when a.status='COMPLETED' then 1 else 0 end),min(case when
            """+FUTURE+" then s.slotDate else null end) "+AUTHORIZED+"""
            and (:term='' or locate(lower(:term),lower(p.displayName))>0)
            group by p.id,p.displayName order by p.displayName,p.id
            """,Object[].class,doctor).setParameter("term",term.strip()).setFirstResult(page*20).setMaxResults(21).getResultList();
        return new Page(rows.stream().limit(20).map(r->new Row((String)r[0],(String)r[1],
            (LocalDate)r[2],(long)r[3],(LocalDate)r[4])).toList(),rows.size()>20);
    }
    private String authorize(Authentication actor,String id){
        var doctor=doctors.extractDoctorId(actor);
        if(scoped("select p.id "+AUTHORIZED+" and p.id=:id",String.class,doctor).setParameter("id",id)
                .setMaxResults(1).getResultList().isEmpty())throw new ResponseStatusException(NOT_FOUND);
        return doctor;
    }
    public Chart chart(Authentication actor,String id){
        String doctor=authorize(actor,id);
        var rows=db.createQuery("""
            select a.appointmentId,s.slotDate,s.slotTime,a.status,a.consultationStatus,p.displayName,a.phone,a.patientEmail
            from AppointmentBooking a join a.slot s join PatientIdentity p on p.id=a.patientIdentityId and p.ownerEmail=a.email
            where p.id=:id and s.doctor.doctorId=:doctor and a.status<>'PAYMENT_PENDING'
            order by s.slotDate desc,s.slotTime desc,a.appointmentId
            """,Object[].class).setParameter("id",id).setParameter("doctor",doctor).getResultList();
        var visits=rows.stream().map(v->new Visit((UUID)v[0],(LocalDate)v[1],(LocalTime)v[2],
            (AppointmentStatus)v[3],(ConsultationStatus)v[4])).toList();
        var entries=db.createQuery("""
            select e.id,e.visitId,e.kind,e.content,e.followUp,e.recordedAt,e.fileType from ClinicalEntry e
            where e.patientId=:id and e.doctorId=:doctor order by e.recordedAt desc,e.id
            """,Object[].class).setParameter("id",id).setParameter("doctor",doctor).getResultList().stream()
            .map(r->new Entry((String)r[0],(UUID)r[1],(String)r[2],(String)r[3],(LocalDate)r[4],(long)r[5],(String)r[6])).toList();
        var first=rows.getFirst();
        return new Chart((String)first[5],(String)first[6],(String)first[7],visits,entries);
    }
    @Transactional
    public void append(Authentication actor,String id,Input body,byte[] attachment){
        if(body.visit()==null||body.kind()==null||body.content()==null||body.content().isBlank()
            ||body.content().length()>4000||(body.kind()==Kind.REPORT)!=(attachment!=null)
            ||(body.kind()==Kind.FOLLOW_UP)!=(body.followUp()!=null))throw new ResponseStatusException(BAD_REQUEST);
        String doctor=authorize(actor,id);
        var b=bookings.lockById(body.visit()).orElseThrow(()->new ResponseStatusException(NOT_FOUND));
        if(!doctor.equals(b.getSlot().getDoctor().getDoctorId())||!id.equals(b.getPatientIdentityId()))
            throw new ResponseStatusException(NOT_FOUND);
        if(b.getStatus()!=AppointmentStatus.COMPLETED && !(b.getConsultationStatus()==ConsultationStatus.IN_CONSULTATION
            && (b.getStatus()==AppointmentStatus.BOOKED||b.getStatus()==AppointmentStatus.RESCHEDULED)))
            throw new ResponseStatusException(CONFLICT,"Choose a started or completed consultation");
        var e=new ClinicalEntry();
        e.setId(UUID.randomUUID().toString());
        e.setDoctorId(doctor);
        e.setPatientId(id);
        e.setVisitId(b.getAppointmentId());
        e.setKind(body.kind().name());
        e.setContent(body.content().strip());
        e.setFollowUp(body.followUp());
        e.setRecordedAt(clock.millis());
        if(attachment!=null){
            if(attachment.length>5*1024*1024)throw new ResponseStatusException(PAYLOAD_TOO_LARGE);
            String magic=HexFormat.of().formatHex(attachment,0,Math.min(8,attachment.length));
            if(magic.startsWith("255044462d"))e.setFileType("pdf");
            else if(magic.startsWith("89504e470d0a1a0a"))e.setFileType("png");
            else if(magic.startsWith("ffd8ff"))e.setFileType("jpg");
            else throw new ResponseStatusException(UNSUPPORTED_MEDIA_TYPE);
            e.setAttachment(attachment);
        }
        db.persist(e);
    }
    public FileData download(Authentication actor,String id,String file){
        String doctor=authorize(actor,id);
        var e=db.createQuery("""
            from ClinicalEntry e where e.id=:file and e.doctorId=:doctor and e.patientId=:id and e.kind='REPORT'
            """,ClinicalEntry.class).setParameter("file",file).setParameter("doctor",doctor)
            .setParameter("id",id).getResultStream().findFirst().orElseThrow(()->new ResponseStatusException(NOT_FOUND));
        return new FileData(e.getFileType(),e.getAttachment());
    }
}
