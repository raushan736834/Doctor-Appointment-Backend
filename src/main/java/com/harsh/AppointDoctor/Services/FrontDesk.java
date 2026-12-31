package com.harsh.AppointDoctor.Services;

import com.harsh.AppointDoctor.Models.*;
import com.harsh.AppointDoctor.Models.DoctorOnboarding.Doctor;
import com.harsh.AppointDoctor.Enums.*;
import com.harsh.AppointDoctor.Repo.DoctorOnboardingRepo.DoctorRepo;
import com.harsh.AppointDoctor.Repo.AppointmentBookingRepo;
import com.harsh.AppointDoctor.Repo.AppointmentSlotRepo;
import jakarta.persistence.*;
import jakarta.validation.constraints.*;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.*;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@Service
@Transactional
@RequiredArgsConstructor
public class FrontDesk {
    private final EntityManager db;
    private final Attendance attendance;
    private final DoctorRepo doctors;
    private final DoctorAppointmentService approved;
    private final AppointmentBookingRepo visits;
    private final AppointmentSlotRepo slots;
    private final DoctorWorkspace queue;
    private final Earnings earnings;
    private final SlotLockService holds;
    private final UserAppointmentService booking;
    private final RescheduleRequests changes;
    private final AuthService auth;
    private final DeskConsent consent;
    private final MailService mail;
    private final Clock clock;

    public record Clinic(String doctor,Long clinic,String label,LocalDate today){}
    public record Staff(@NotBlank @Email @Size(max=254) String email,@NotBlank @Size(max=80) String name){}
    public record Member(Long id,String email){}
    public record Event(String actor,String operation,String reference,long at){}
    public record Team(List<Member> members,List<Event> audit){}
    public record Row(UUID id,String slot,String patient,LocalTime time,AppointmentStatus status,
                      ConsultationStatus phase,Integer token,Long due,boolean movable,boolean canMarkMissed,Long rescheduleUntil,boolean inPersonWalkIn){}
    public record Opening(String slot,LocalDate date,LocalTime time){}
    public record Day(LocalDate date,List<Row> rows,List<Opening> openings,boolean paused,Integer fee){}
    public record Registration(@NotBlank @Email @Size(max=254) String email,
        @NotBlank @Size(max=100) String name,@Pattern(regexp="[0-9]{7,15}") @NotNull String phone,
        @NotBlank String slot,boolean walkIn,String code){}
    public record Move(@NotBlank String slot,@NotBlank String target){}

    static boolean receptionist(Authentication actor){
        return actor.getAuthorities().stream().anyMatch(a->"ROLE_RECEPTIONIST".equals(a.getAuthority()));
    }
    private Clinic clinic(Doctor d){
        var c=d.getClinicInfos();
        return new Clinic(d.getDoctorId(),c.getId(),c.getClinicName()+" · Dr. "+d.getFirstName()+" "+d.getLastName(),LocalDate.now(clock));
    }
    private Doctor owner(Authentication actor){
        var d=doctors.lockReview(approved.extractDoctorId(actor)).orElseThrow(()->new ResponseStatusException(FORBIDDEN));
        db.refresh(d,LockModeType.PESSIMISTIC_WRITE);
        if(d.getClinicInfos()==null || d.getAccountStatus()!=AccountStatus.COMPLETE)throw new ResponseStatusException(FORBIDDEN);
        return d;
    }
    @Transactional(readOnly=true)
    public List<Clinic> clinics(Authentication actor){
        if(!receptionist(actor)){
            var doctor=db.find(Doctor.class,approved.extractDoctorId(actor));
            return doctor.getClinicInfos()==null?List.of():List.of(clinic(doctor));
        }
        return db.createQuery("""
            select d from Doctor d, ClinicAssignment a where a.doctorId=d.doctorId and a.clinicId=d.clinicInfos.id
            and a.staff=:email and a.active=true and d.accountStatus='COMPLETE' order by d.doctorId
            """,Doctor.class).setParameter("email",actor.getName()).getResultList().stream().map(this::clinic).toList();
    }
    private Doctor scope(Authentication actor,String id,Long clinic){
        var d=doctors.lockReview(id).orElseThrow(()->new ResponseStatusException(FORBIDDEN));
        db.refresh(d,LockModeType.PESSIMISTIC_WRITE);
        if(d.getAccountStatus()!=AccountStatus.COMPLETE || d.getClinicInfos()==null || !clinic.equals(d.getClinicInfos().getId()))
            throw new ResponseStatusException(FORBIDDEN);
        if(receptionist(actor)){
            if(assignment(d,actor.getName()).filter(a->a.active && actor.getName().equals(a.staff)).isEmpty())
                throw new ResponseStatusException(FORBIDDEN);
        }else if(!id.equals(approved.extractDoctorId(actor)))throw new ResponseStatusException(FORBIDDEN);
        return d;
    }
    private Optional<ClinicAssignment> assignment(Doctor d,String email){
        return db.createQuery("from ClinicAssignment a where a.doctorId=:id and a.clinicId=:clinic and a.staff=:email",ClinicAssignment.class)
            .setParameter("id",d.getDoctorId()).setParameter("clinic",d.getClinicInfos().getId()).setParameter("email",email)
            .setLockMode(LockModeType.PESSIMISTIC_WRITE).getResultList().stream().findFirst();
    }
    private void audit(Doctor d,Authentication actor,String operation,Object reference){
        var e=new DeskEvent();
        e.doctorId=d.getDoctorId();e.clinicId=d.getClinicInfos().getId();e.actor=actor.getName();
        e.operation=operation;e.reference=Objects.toString(reference,null);e.occurredAt=clock.millis();
        db.persist(e);
    }
    public Team team(Authentication actor){
        var d=owner(actor);
        var staff=db.createQuery("from ClinicAssignment a where a.doctorId=:id and a.clinicId=:clinic and a.active=true",ClinicAssignment.class)
            .setParameter("id",d.getDoctorId()).setParameter("clinic",d.getClinicInfos().getId()).getResultList().stream()
            .map(a->new Member(a.id,a.staff)).toList();
        var events=db.createQuery("from DeskEvent e where e.doctorId=:id and e.clinicId=:clinic order by e.id desc",DeskEvent.class)
            .setParameter("id",d.getDoctorId()).setParameter("clinic",d.getClinicInfos().getId()).setMaxResults(100)
            .getResultList().stream().map(e->new Event(e.actor,e.operation,e.reference,e.occurredAt)).toList();
        return new Team(staff,events);
    }
    private Users account(String email,String name){
        var u=new Users();u.setEmail(email);u.setFirstName(name.strip());u.setLastName("");
        return u;
    }
    public void assign(Authentication actor,Staff form){
        var d=owner(actor);
        var email=form.email().toLowerCase(Locale.ROOT);
        var u=db.find(Users.class,email,LockModeType.PESSIMISTIC_WRITE);
        if(u==null){
            u=account(email,form.name());u.setRoles(List.of(Role.RECEPTIONIST));
            u.setPassword("!"); // Disabled password until mailbox owner completes recovery.
            db.persist(u);
        }else if(!u.getRoles().equals(List.of(Role.RECEPTIONIST)) || !email.equals(u.getEmail()) || u.getUserStatus()!=UserAccountStatus.ACTIVE)
            throw new ResponseStatusException(CONFLICT,"Use a dedicated staff email");
        var a=assignment(d,email).orElseGet(ClinicAssignment::new);
        if(a.active)throw new ResponseStatusException(CONFLICT);
        a.doctorId=d.getDoctorId();a.clinicId=d.getClinicInfos().getId();a.staff=email;a.active=true;
        if(a.id==null)db.persist(a);
        audit(d,actor,"ASSIGN",email);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization(){
            @Override public void afterCommit(){
                mail.sendSimpleEmail(email,"HeyDoctor front desk access",
                    "You have been assigned to a clinic. Sign in to HeyDoctor. For first access use Forgot password with this email.");
            }
        });
    }
    public void revoke(Authentication actor,Long id){
        var d=owner(actor);
        var a=db.find(ClinicAssignment.class,id,LockModeType.PESSIMISTIC_WRITE);
        if(a==null||!a.active||!d.getDoctorId().equals(a.doctorId)||!d.getClinicInfos().getId().equals(a.clinicId))
            throw new ResponseStatusException(NOT_FOUND);
        a.active=false;audit(d,actor,"REVOKE",a.staff);
    }
    private boolean future(AppointmentSlot s){
        return s.getSlotDate().atTime(s.getSlotTime()).isAfter(LocalDateTime.now(clock));
    }
    private boolean movable(AppointmentBooking b){
        return (b.getStatus()==AppointmentStatus.BOOKED||b.getStatus()==AppointmentStatus.RESCHEDULED)
            && b.getConsultationStatus()==ConsultationStatus.SCHEDULED && b.getPendingCancellationEvent()==null && future(b.getSlot());
    }
    private Row row(AppointmentBooking b){
        var s=b.getSlot();
        Integer fee=b.getFollowUpFee()==null?b.getAgreedFee():b.getFollowUpFee();
        boolean due=b.getStatus()==AppointmentStatus.COMPLETED && "CASH".equalsIgnoreCase(b.getSelectedPayment())
            && fee!=null && fee>0 && b.getPayment()==null && b.getPendingCancellationEvent()==null
            && db.find(CashReceipt.class,b.getAppointmentId())==null;
        return new Row(b.getAppointmentId(),s.getSlotId(),b.getFullName(),s.getSlotTime(),b.getStatus(),
            b.getConsultationStatus(),b.getQueueToken(),due?100L*fee:null,movable(b),
            b.getConsultationStartedAt()==null && b.getStatus()!=AppointmentStatus.COMPLETED &&
            Attendance.eligible(b.getConsultationStatus(),s.getSlotDate().atTime(s.getSlotTime()),LocalDateTime.now(clock),attendance.graceMinutes()),
            DoctorRescheduling.deadline(s.getSlotDate(),s.getSlotTime(),clock),WalkIn.unlinked(b.getEmail()));
    }
    public Day day(Authentication actor,String doctor,Long clinic,LocalDate date){
        var d=scope(actor,doctor,clinic);
        if(date.isBefore(LocalDate.now(clock)))throw new ResponseStatusException(BAD_REQUEST);
        var rows=db.createQuery("""
            from AppointmentBooking b where b.slot.doctor.doctorId=:id and b.slot.slotDate=:date
            and b.status in ('BOOKED','RESCHEDULED','COMPLETED') and b.pendingCancellationEvent is null order by b.slot.slotTime
            """,AppointmentBooking.class).setParameter("id",doctor).setParameter("date",date).getResultList().stream().map(this::row).toList();
        var openings=db.createQuery("""
            from AppointmentSlot s where s.doctor.doctorId=:id and s.slotDate=:date and s.status='AVAILABLE'
            and s.closedBySchedule=false and s.atCapacity=false order by s.slotTime
            """,AppointmentSlot.class).setParameter("id",doctor).setParameter("date",date).getResultList().stream()
            .filter(this::future).map(s->new Opening(s.getSlotId(),date,s.getSlotTime())).toList();
        audit(d,actor,"DAY",date);
        return new Day(date,rows,openings,date.equals(d.getPausedOn()),
            d.getProfessional()==null?null:d.getProfessional().getConsultationFees());
    }
    public void progress(Authentication actor,String doctor,Long clinic,UUID id,DoctorWorkspace.Action action,DoctorWorkspace.Transition input){
        var d=scope(actor,doctor,clinic);
        if(!allowed(action))throw new ResponseStatusException(FORBIDDEN);
        queue.progressFor(actor.getName(),doctor,id,action,input);
        audit(d,actor,action.name(),id);
    }
    static boolean allowed(DoctorWorkspace.Action a){
        return switch(a){case CHECK_IN, ENQUEUE, SKIP, RETURN, NO_SHOW_VISIT -> true; default -> false;};
    }
    public void control(Authentication actor,String doctor,Long clinic,DoctorWorkspace.Control action,DoctorWorkspace.Command input){
        var d=scope(actor,doctor,clinic);
        queue.controlFor(doctor,action,input);
        audit(d,actor,action.name(),input.day());
    }
    private AppointmentBooking visit(String doctor,UUID id){
        var b=visits.lockById(id).orElseThrow(()->new ResponseStatusException(NOT_FOUND));
        if(!doctor.equals(b.getSlot().getDoctor().getDoctorId()) || b.getSlot().getSlotDate().isBefore(LocalDate.now(clock)))
            throw new ResponseStatusException(NOT_FOUND);
        return b;
    }
    public Earnings.Receipt cash(Authentication actor,String doctor,Long clinic,UUID id,Earnings.CollectionRequest input){
        var d=scope(actor,doctor,clinic);
        visit(doctor,id);
        var receipt=earnings.collectFor(doctor,actor,id,input);
        audit(d,actor,"CASH_RECEIPT",receipt.number());
        return receipt;
    }
    public String propose(Authentication actor,String doctor,Long clinic,UUID id,Move input){
        var d=scope(actor,doctor,clinic);
        var b=visit(doctor,id);
        if(!input.slot().equals(b.getSlot().getSlotId()))throw RescheduleError.ORIGINAL_APPOINTMENT_CHANGED.conflict();
        RescheduleError.checkSource(b,clock);
        if(!movable(b))throw RescheduleError.PROPOSAL_NOT_ALLOWED.conflict();
        var request=changes.propose(b,input.target(),actor.getName(),receptionist(actor)?"RECEPTIONIST":"DOCTOR");
        audit(d,actor,"PROPOSE",id);
        return request;
    }
    public WalkIn.Ticket walkIn(Authentication actor,String doctor,Long clinic,WalkIn.Intake input){
        var d=scope(actor,doctor,clinic);
        String key=input.key(actor.getName(),doctor,clinic);
        // A locking read sees a concurrent commit even under MySQL repeatable read.
        var previous=db.createQuery("from AppointmentBooking b where b.requestKey=:key",AppointmentBooking.class)
            .setParameter("key",key).setLockMode(LockModeType.PESSIMISTIC_WRITE).getResultList();
        if(!previous.isEmpty()){
            var b=previous.get(0);
            if(!doctor.equals(b.getSlot().getDoctor().getDoctorId()) || !input.matches(b))
                throw new ResponseStatusException(CONFLICT);
            audit(d,actor,"WALK_IN_REPLAY",b.getAppointmentId());
            return ticket(b,true);
        }
        var s=slots.lockById(input.slot()).orElseThrow(()->new ResponseStatusException(CONFLICT));
        db.refresh(s,LockModeType.PESSIMISTIC_WRITE);
        if(d.getProfessional()==null || !input.available(s,doctor,d.getProfessional().getConsultationFees(),clock))
            throw new ResponseStatusException(CONFLICT);
        String hold="arrival:"+UUID.randomUUID();
        if(!holds.lockSlot(doctor,s.getSlotDate(),s.getSlotTime(),hold))throw new ResponseStatusException(CONFLICT);
        holds.releaseTemporaryHold(s,hold);
        var b=booking.bookWalkIn(s,input,key);
        queue.progressFor(actor.getName(),doctor,b.getAppointmentId(),DoctorWorkspace.Action.CHECK_IN,new DoctorWorkspace.Transition(s.getSlotId()));
        audit(d,actor,"WALK_IN_IN_PERSON",b.getAppointmentId());
        return ticket(b,false);
    }

    private WalkIn.Ticket ticket(AppointmentBooking b,boolean replay){
        String status=switch(b.getStatus()){
            case BOOKED,RESCHEDULED -> b.getConsultationStatus().name();
            default -> b.getStatus().name();
        };
        return new WalkIn.Ticket(b.getAppointmentId(),b.getQueueToken(),b.getSlot().getSlotTime(),status,replay);
    }

    public UUID register(Authentication actor,String doctor,Long clinic,Registration form,boolean confirm){
        return schedule(actor,scope(actor,doctor,clinic),form,confirm);
    }

    public UUID adminBooking(Authentication actor,String doctor,Registration form,boolean confirm){
        if(actor.getAuthorities().stream().noneMatch(a->Set.of("ROLE_ADMIN","ROLE_ADMIN_SUPPORT").contains(a.getAuthority())))
            throw new ResponseStatusException(FORBIDDEN);
        if(form.walkIn() || (confirm && (form.code()==null || !form.code().matches("[0-9]{8}"))))
            throw new ResponseStatusException(BAD_REQUEST);
        var d=doctors.lockReview(doctor).orElseThrow(()->new ResponseStatusException(NOT_FOUND));
        db.refresh(d,LockModeType.PESSIMISTIC_WRITE);
        if(d.getAccountStatus()!=AccountStatus.COMPLETE || d.getClinicInfos()==null)
            throw new ResponseStatusException(CONFLICT);
        var id=schedule(actor,d,form,confirm);
        db.persist(new AdminEvent(actor.getName(),confirm?"APPOINTMENT_BOOKED":"BOOKING_CODE_REQUESTED",
            confirm?id.toString():form.slot()));
        return id;
    }

    private UUID schedule(Authentication actor,Doctor d,Registration form,boolean confirm){
        String doctor=d.getDoctorId();
        Long clinic=d.getClinicInfos().getId();
        var s=slots.lockById(form.slot()).orElseThrow(()->new ResponseStatusException(NOT_FOUND));
        if(!doctor.equals(s.getDoctor().getDoctorId())||!future(s)||s.isUnavailable()||s.getStatus()!=SlotStatus.AVAILABLE
            ||(form.walkIn()&&!s.getSlotDate().equals(LocalDate.now(clock))))throw new ResponseStatusException(CONFLICT);
        if(d.getProfessional()==null)throw new ResponseStatusException(CONFLICT);
        var details=clinic(d).label()+" on "+s.getSlotDate()+" "+s.getSlotTime()+" ("+clock.getZone()+"), INR "+d.getProfessional().getConsultationFees();
        if(!confirm){
            audit(d,actor,"REQUEST_CODE",s.getSlotId());
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization(){
                @Override public void afterCommit(){consent.send(actor.getName(),clinic,form,details);}
            });
            return null;
        }
        consent.verify(actor.getName(),clinic,form,details);
        String email=form.email();
        var u=db.find(Users.class,email,LockModeType.PESSIMISTIC_WRITE);
        if(u==null){
            u=account(email,form.name());u.setRoles(List.of(Role.USER));
            u.setPassword(UUID.randomUUID().toString());
            auth.register(u);
        }else if(!email.equals(u.getEmail())||u.getRoles().size()!=1||!u.getRoles().contains(Role.USER)||u.getUserStatus()!=UserAccountStatus.ACTIVE)
            throw new ResponseStatusException(CONFLICT);
        if(!holds.lockSlot(doctor,s.getSlotDate(),s.getSlotTime(),email))throw new ResponseStatusException(CONFLICT);
        holds.releaseTemporaryHold(s,email);
        var input=new AppointmentBooking();
        input.setFullName(form.name().strip());input.setPhone(form.phone());input.setPatientEmail(email);
        input.setSelectedPayment("CASH");input.setSelectedPatient("OTHER");
        var b=booking.confirmBooking(form.slot(),input,null,email,null);
        if(form.walkIn())queue.progressFor(actor.getName(),doctor,b.getAppointmentId(),DoctorWorkspace.Action.CHECK_IN,new DoctorWorkspace.Transition(form.slot()));
        audit(d,actor,form.walkIn()?"WALK_IN":"SCHEDULE",b.getAppointmentId());
        return b.getAppointmentId();
    }
}
