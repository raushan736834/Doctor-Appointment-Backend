package com.harsh.AppointDoctor.Services;

import com.harsh.AppointDoctor.Models.*;
import jakarta.persistence.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@Service
@RequiredArgsConstructor
public class PatientIdentities {
    private final EntityManager db;
    // Called with the booking row locked. Never infer a shared chart from a name or email.
    void ensureVisitIdentity(AppointmentBooking b,String actor){
        if(b.getPatientIdentityId()!=null && !b.getPatientIdentityId().isBlank())return;
        var id=b.getAppointmentId();
        if(b.getCompletedAt()!=null || b.getEmail()==null || b.getEmail().isBlank()
            || b.getFullName()==null || b.getFullName().isBlank()
            || db.find(ConsultationDraft.class,id)!=null
            || !db.createQuery("select r.id from SignedConsultation r where r.visitId=:id",String.class)
                .setParameter("id",id).setMaxResults(1).getResultList().isEmpty())
            throw new ResponseStatusException(CONFLICT,"Patient link needs review");
        var patient=new PatientIdentity(b.getEmail(),b.getFullName().strip(),
            WalkIn.unlinked(b.getEmail())?"WALK_IN":"LEGACY");
        db.persist(patient);
        b.setPatientIdentityId(patient.getId());
        audit.write(id,actor,"CREATE_VISIT_IDENTITY");
    }
    private final ConsultationLog audit;
    public record Choice(String id,String name){}

    @Transactional(readOnly=true)
    public List<Choice> family(String owner){
        return db.createQuery("from PatientIdentity p where p.ownerEmail=:email and p.identityKind='OTHER' order by p.displayName,p.id",PatientIdentity.class)
            .setParameter("email",owner).getResultList().stream().filter(p->owner.equals(p.getOwnerEmail()))
            .map(p->new Choice(p.getId(),p.getDisplayName())).toList();
    }

    // The signed-in account supplies ownership. A dependent is reused only by explicit ID.
    String resolve(String owner,AppointmentBooking form){
        String kind=form.getSelectedPatient();
        String name=Objects.toString(form.getFullName(),"").strip();
        if(name.isEmpty()||name.length()>255)throw new ResponseStatusException(BAD_REQUEST,"Patient name required");
        String requested=form.getPatientIdentityId();
        if(requested!=null){
            var p=db.find(PatientIdentity.class,requested);
            if(p==null||!owner.equals(p.getOwnerEmail())||!"OTHER".equals(kind)||!"OTHER".equals(p.getIdentityKind())
                ||!name.equals(p.getDisplayName()))throw new ResponseStatusException(BAD_REQUEST,"Invalid patient selection");
            return p.getId();
        }
        if("SELF".equals(kind)){
            if(db.find(Users.class,owner,LockModeType.PESSIMISTIC_WRITE)==null)throw new ResponseStatusException(FORBIDDEN);
            var existing=db.createQuery("from PatientIdentity p where p.ownerEmail=:owner and p.identityKind='SELF'",PatientIdentity.class)
                .setParameter("owner",owner).setLockMode(LockModeType.PESSIMISTIC_WRITE).getResultList();
            for(var p:existing)if(owner.equals(p.getOwnerEmail())&&name.equalsIgnoreCase(p.getDisplayName()))return p.getId();
        }else if(WalkIn.unlinked(owner))kind="WALK_IN";
        else if(!"OTHER".equals(kind))kind="LEGACY";
        var p=new PatientIdentity(owner,name,kind);
        db.persist(p);
        return p.getId();
    }
}
