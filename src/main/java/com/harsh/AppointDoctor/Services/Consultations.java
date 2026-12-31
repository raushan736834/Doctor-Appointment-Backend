package com.harsh.AppointDoctor.Services;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.harsh.AppointDoctor.Enums.*;
import com.harsh.AppointDoctor.Models.*;
import com.harsh.AppointDoctor.Repo.AppointmentBookingRepo;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@Service @RequiredArgsConstructor
@Transactional
public class Consultations {
    private final EntityManager db;
    private final Clock clock;
    private final PatientIdentities identities;
    private final ObjectMapper mapper;
    private final DoctorAppointmentService doctors;
    private final AppointmentBookingRepo bookings;
    private final ClinicalSignature signature;
    private final ConsultationLog audit;
    private final NotificationService notifications;

    public record Form(String complaint,Integer systolic,Integer diastolic,BigDecimal weightKg,
                       BigDecimal temperatureC,Integer spo2,String findings,String diagnosis,
                       String treatment,String privateNotes,String instructions){}
    public record Edit(Long version,Form form,boolean attest,String reason){}
    public record Revision(UUID visit,String patientId,String doctorId,String signer,int number,
                           long started,long ended,long signedAt,String reason,String priorSeal,Form form){}
    public record Workspace(String name,Integer token,String patientId,long started,Long ended,String zone,
                            long version,Long savedAt,Form draft,List<Revision> history,boolean signingReady){}
    public record Saved(long version,long savedAt){}
    public record Instructions(String instructions,int revision,long updatedAt){}

    private static void check(boolean ok){
        if(!ok)throw new ResponseStatusException(BAD_REQUEST,"Invalid consultation fields");
    }
    static void validate(Edit edit,boolean signing,boolean amendment){
        check(edit!=null&&edit.version()!=null&&edit.version()>=0&&edit.form()!=null);
        var f=edit.form();
        for(String s:new String[]{f.complaint(),f.findings(),f.diagnosis(),f.treatment(),f.privateNotes(),f.instructions()})
            check(s==null||s.length()<=6000);
        check(f.systolic()==null||f.systolic()>0&&f.systolic()<=400);
        check(f.diastolic()==null||f.diastolic()>0&&f.diastolic()<=300);
        check(f.weightKg()==null||f.weightKg().signum()>0&&f.weightKg().doubleValue()<=1000&&f.weightKg().scale()<=3);
        check(f.temperatureC()==null||f.temperatureC().doubleValue()>=10&&f.temperatureC().doubleValue()<=60&&f.temperatureC().scale()<=2);
        check(f.spo2()==null||f.spo2()>=0&&f.spo2()<=100);
        if(signing){
            check(edit.attest()&&f.complaint()!=null&&!f.complaint().isBlank()&&f.treatment()!=null&&!f.treatment().isBlank());
            check((f.systolic()==null&&f.diastolic()==null)||
                (f.systolic()!=null&&f.diastolic()!=null&&f.systolic()>f.diastolic()));
            if(amendment)check(edit.reason()!=null&&!edit.reason().isBlank()&&edit.reason().length()<=500);
        }
    }
    private ResponseStatusException denied(UUID id,Authentication actor){
        audit.denied(id,actor.getName());
        return new ResponseStatusException(NOT_FOUND);
    }
    public static class VisitConflict extends RuntimeException {
        public VisitConflict(String code){super(code);}
    }

    // Older queue versions stored the start timestamp before a separate phase existed.
    // Only the assigned doctor can reconcile it, through the locked preparation request.
    private void reconcilePhase(AppointmentBooking b,Authentication actor,boolean prepare){
        var phase=b.getConsultationStatus();
        if(phase==ConsultationStatus.IN_CONSULTATION)return;
        if(phase!=null && phase!=ConsultationStatus.SCHEDULED && phase!=ConsultationStatus.WAITING
            && phase!=ConsultationStatus.CHECKED_IN && phase!=ConsultationStatus.CALLED)
            throw new VisitConflict("VISIT_PHASE_CONFLICT");
        var slot=b.getSlot();
        var started=Instant.ofEpochMilli(b.getConsultationStartedAt()).atZone(clock.getZone());
        if(slot.getStatus()!=SlotStatus.BOOKED || b.getCheckedInAt()==null
            || b.getCheckedInAt()>b.getConsultationStartedAt() || started.toInstant().isAfter(clock.instant())
            || !started.toLocalDate().equals(slot.getSlotDate()) || started.toLocalTime().isBefore(slot.getSlotTime()))
            throw new VisitConflict("VISIT_TIMELINE_CONFLICT");
        if(!prepare)throw new VisitConflict("VISIT_PHASE_REPAIR_REQUIRED");
        if(!records(b.getAppointmentId(),true).isEmpty())throw new VisitConflict("VISIT_RECORD_CONFLICT");
        b.setConsultationStatus(ConsultationStatus.IN_CONSULTATION);
        audit.write(b.getAppointmentId(),actor.getName(),"RESTORE_STARTED_PHASE");
    }
    private AppointmentBooking visit(UUID id,Authentication actor,boolean write,boolean prepare){
        var doctor=doctors.extractDoctorId(actor);
        var b=(write?bookings.lockById(id):bookings.findById(id)).orElseThrow(()->denied(id,actor));
        if(!doctor.equals(b.getSlot().getDoctor().getDoctorId()))throw denied(id,actor);
        var status=b.getStatus();
        boolean running=status==AppointmentStatus.BOOKED || status==AppointmentStatus.RESCHEDULED;
        if(status==AppointmentStatus.CANCEL_PENDING || b.getPendingCancellationEvent()!=null)
            throw new VisitConflict("VISIT_CANCELLATION_PENDING");
        if(!running && status!=AppointmentStatus.COMPLETED)throw new VisitConflict("VISIT_INACTIVE");
        if(!running && (b.getCompletedAt()==null || b.getConsultationStartedAt()==null))
            throw new VisitConflict("VISIT_NO_SIGNED_RECORD");
        if(running && (b.getCompletedAt()!=null || b.getCompletedBy()!=null))
            throw new VisitConflict("VISIT_RECORD_CONFLICT");
        if(b.getConsultationStartedAt()==null)
            throw new VisitConflict(b.getConsultationStatus()==ConsultationStatus.IN_CONSULTATION
                ?"VISIT_START_TIME_MISSING":"VISIT_NOT_STARTED");
        if(running)reconcilePhase(b,actor,prepare);
        if(b.getPatientIdentityId()==null||b.getPatientIdentityId().isBlank()){
            if(!running || b.getSlot().getStatus()!=SlotStatus.BOOKED)
                throw new VisitConflict("VISIT_RECORD_CONFLICT");
            if(!prepare)throw new VisitConflict("VISIT_IDENTITY_REQUIRED");
            identities.ensureVisitIdentity(b,actor.getName());
        }
        return b;
    }
    private String encode(Object value){
        try{return mapper.writeValueAsString(value);}
        catch(JsonProcessingException ex){throw new IllegalStateException("Cannot encode consultation");}
    }
    private <T> T decode(String value,Class<T> type){
        try{return mapper.readValue(value,type);}
        catch(JsonProcessingException ex){throw new IllegalStateException("Invalid clinical record");}
    }
    private List<SignedConsultation> records(UUID id,boolean write){
        var q=db.createQuery("from SignedConsultation s where s.visitId=:id order by s.revision",SignedConsultation.class)
            .setParameter("id",id);
        if(write)q.setLockMode(LockModeType.PESSIMISTIC_WRITE);
        return q.getResultList();
    }
    private List<Revision> verify(AppointmentBooking b,List<SignedConsultation> rows){
        List<Revision> result=new ArrayList<>();
        String last=null;
        for(var row:rows){
            if(!signature.verify(row.getPayload(),row.getSeal()))throw new ResponseStatusException(CONFLICT,"Signature invalid");
            var r=decode(row.getPayload(),Revision.class);
            if(!r.visit().equals(b.getAppointmentId())||!r.patientId().equals(b.getPatientIdentityId())
                ||!r.doctorId().equals(b.getSlot().getDoctor().getDoctorId())||r.number()!=result.size()+1
                ||row.getRevision()!=r.number()||!Objects.equals(r.priorSeal(),last)
                ||!Objects.equals(b.getCompletedAt(),r.ended())||!Objects.equals(b.getConsultationStartedAt(),r.started()))
                throw new ResponseStatusException(CONFLICT,"Record mismatch");
            last=row.getSeal();
            result.add(r);
        }
        return result;
    }
    private ConsultationDraft draft(AppointmentBooking b,boolean write){
        var d=db.find(ConsultationDraft.class,b.getAppointmentId(),write?LockModeType.PESSIMISTIC_WRITE:LockModeType.NONE);
        if(d!=null&&(!d.getDoctorId().equals(b.getSlot().getDoctor().getDoctorId())||!d.getPatientId().equals(b.getPatientIdentityId())))
            throw new ResponseStatusException(CONFLICT);
        return d;
    }
    public Workspace open(UUID id,Authentication actor){
        return workspace(visit(id,actor,false,false),actor);
    }
    public Workspace prepare(UUID id,Authentication actor){
        return workspace(visit(id,actor,true,true),actor);
    }
    private Workspace workspace(AppointmentBooking b,Authentication actor){
        UUID id=b.getAppointmentId();
        var d=draft(b,false);
        var history=verify(b,records(id,false));
        if(b.getCompletedAt()!=null&&history.isEmpty())throw new VisitConflict("VISIT_NO_SIGNED_RECORD");
        audit.write(id,actor.getName(),"READ_WORKSPACE");
        return new Workspace(b.getFullName(),b.getQueueToken(),b.getPatientIdentityId(),b.getConsultationStartedAt(),
            b.getCompletedAt(),clock.getZone().getId(),d==null?0:d.getEditNumber(),d==null?null:d.getSavedAt(),
            d==null||d.getBody()==null?null:decode(d.getBody(),Form.class),history,signature.ready());
    }
    public Saved save(UUID id,Authentication actor,Edit edit,boolean signing){
        var b=visit(id,actor,true,false);
        var d=draft(b,true);
        var rows=records(id,true);
        boolean amendment=b.getCompletedAt()!=null;
        if(amendment==rows.isEmpty()||amendment&&!signing)
            throw new ResponseStatusException(CONFLICT,"Signed records require an amendment");
        validate(edit,signing,amendment);
        if(edit.version()!=(d==null?0L:d.getEditNumber()))throw new ResponseStatusException(CONFLICT,"Stale draft");
        if(d==null){
            d=new ConsultationDraft();
            d.setVisitId(id);d.setDoctorId(b.getSlot().getDoctor().getDoctorId());d.setPatientId(b.getPatientIdentityId());
            db.persist(d);
        }
        d.setEditNumber(d.getEditNumber()+1);
        d.setSavedAt(clock.millis());
        if(signing){
            verify(b,rows);
            if(!amendment)doctors.markAppointmentAsComplete(id,actor);
            else notifications.sendNotification(b.getEmail(),"Consultation updated","Review the latest instructions in My Appointments.",b.getStatus(),id.toString());
            var revision=new Revision(id,d.getPatientId(),d.getDoctorId(),actor.getName(),rows.size()+1,
                b.getConsultationStartedAt(),b.getCompletedAt(),clock.millis(),amendment?edit.reason().strip():null,
                rows.isEmpty()?null:rows.getLast().getSeal(),edit.form());
            String payload=encode(revision);
            db.persist(new SignedConsultation(UUID.randomUUID().toString(),id,revision.number(),payload,signature.sign(payload)));
            d.setBody(null);
        }else d.setBody(encode(edit.form()));
        audit.write(id,actor.getName(),signing?(amendment?"AMEND":"SIGN"):"SAVE_DRAFT");
        return new Saved(d.getEditNumber(),d.getSavedAt());
    }
    public Instructions instructions(UUID id,Authentication actor){
        var b=bookings.findByAppointmentIdAndEmail(id,actor.getName()).orElseThrow(()->denied(id,actor));
        if(!actor.getName().equals(b.getEmail())||b.getStatus()!=AppointmentStatus.COMPLETED)throw denied(id,actor);
        var history=verify(b,records(id,false));
        audit.write(id,actor.getName(),"READ_INSTRUCTIONS");
        if(history.isEmpty())return new Instructions(null,0,0);
        var latest=history.getLast();
        return new Instructions(latest.form().instructions(),latest.number(),latest.signedAt());
    }
}
