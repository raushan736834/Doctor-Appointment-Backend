package com.harsh.AppointDoctor.Services;

import com.harsh.AppointDoctor.Enums.*;
import com.harsh.AppointDoctor.Models.*;
import com.harsh.AppointDoctor.Repo.AppointmentBookingRepo;
import jakarta.persistence.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.time.*;
import java.util.*;
import static com.harsh.AppointDoctor.Services.AdminAccess.Scope.*;
import static org.springframework.http.HttpStatus.*;

@Service
@RequiredArgsConstructor
public class AppointmentDesk {
    private final AppointmentBookingRepo bookings;
    private final EntityManager db;
    private final AdminAccess access;
    private final CommonAppointmentService visits;
    private final AdminRefundService refunds;
    private final Clock clock;
    private final ClinicSchedule schedule;
    private final RescheduleRequests requests;

    public enum Action { CANCEL, REQUEST, APPROVE, DECLINE, MOVE }
    public record Snapshot(@NotNull UUID id, @NotBlank String slotId, Long requestId,
                           String receiptId, Integer expectedPaise) {}
    public record Change(@NotNull Action action, @NotBlank @Size(max=200) String reason,
                         @Valid @NotNull Snapshot visit, String target, Boolean confirmRequest) {}
    public record Emergency(@NotBlank String doctorId, @NotNull LocalDate date,
                            @NotBlank @Size(max=200) String reason,
                            @NotNull @Size(min=2,max=20) List<@NotNull @Valid Snapshot> visits) {}
    public record Slot(String id, LocalTime time) {}
    public record Entry(long time,String action,String actor,String reason) {}
    public record Money(String receiptId,String paymentId,String orderId,Integer amountPaise,
                        Long capturedAt,RefundStatus status,String refundId,Long started,String review) {}
    public record Detail(UUID id,String patient,String doctorId,String doctor,LocalDate date,LocalTime time,
                         String slotId,AppointmentStatus status,String method,boolean upcoming,boolean movable,
                         boolean cancellable,Long requestId,boolean inConsultation,Money payment,List<Entry> history) {}

    private static void check(boolean valid) {
        if(!valid) throw new ResponseStatusException(CONFLICT);
    }
    private boolean upcoming(AppointmentBooking b) {
        var s=b.getSlot();
        return b.getConsultationStartedAt()==null && (b.getStatus()==AppointmentStatus.BOOKED || b.getStatus()==AppointmentStatus.RESCHEDULED)
            && s.getStatus()==SlotStatus.BOOKED && s.getSlotDate().atTime(s.getSlotTime()).isAfter(LocalDateTime.now(clock));
    }
    private boolean cash(AppointmentBooking b) {
        return "CASH".equalsIgnoreCase(b.getSelectedPayment()) && b.getPayment()==null;
    }
    private boolean eligible(AppointmentBooking b) {
        return cash(b) || ("ONLINE".equalsIgnoreCase(b.getSelectedPayment()) && b.getPayment()!=null
            && b.getPayment().canRequestFullRefund());
    }
    private boolean movable(AppointmentBooking b) {
        if(b.getEmail()==null)return false;
        var patient=db.find(Users.class,b.getEmail());
        return patient!=null && patient.getUserStatus()==UserAccountStatus.ACTIVE && upcoming(b) && eligible(b) && b.getSlot().getDoctor().getAccountStatus()==AccountStatus.COMPLETE
            && b.getPendingCancellationEvent()==null;
    }

    @Transactional(readOnly=true)
    public Detail detail(UUID id,String actor) {
        var scope=access.scope(actor);
        if(scope==NONE)throw new ResponseStatusException(FORBIDDEN);
        var b=bookings.findById(id).orElseThrow(()->new ResponseStatusException(NOT_FOUND));
        var s=b.getSlot();
        var d=s.getDoctor();
        var p=b.getPayment();
        Money money=p==null || scope==SUPPORT ? null : new Money(p.getReceiptId(),p.getPaymentId(),p.getOrderId(),
            p.getAmountPaise(),p.getCapturedAtMs(),p.getRefundStatus(),p.getRefundId(),p.getRefundStartedMs(),p.getReviewReason());
        var history=new ArrayList<Entry>();
        for(var e:db.createQuery("from AdminEvent e where e.targetId=:id order by e.id desc",AdminEvent.class)
                .setParameter("id",id.toString()).setMaxResults(100).getResultList()){
            if(scope==FINANCE && !"FULL_REFUND_REQUESTED".equals(e.getActionName()))continue;
            history.add(new Entry(e.getOccurredAt(),e.getActionName(),scope==FULL?e.getActor():null,
                    scope==FULL?e.getReason():null));
        }
        if(money!=null){
            if(money.capturedAt()!=null)history.add(new Entry(money.capturedAt(),"PAYMENT_CAPTURED",null,null));
            if(money.started()!=null)history.add(new Entry(money.started(),"REFUND_STARTED",null,null));
        }
        if(scope!=FINANCE){
            for(var n:db.createQuery("from Notification n where n.appointmentId=:id and n.userEmail=:email order by n.id desc",Notification.class)
                    .setParameter("id",id.toString()).setParameter("email",b.getEmail()).setMaxResults(100).getResultList())
                history.add(new Entry(n.getCreatedAt().getTime(),"PATIENT_NOTIFICATION_"+n.getType(),null,null));
            if(b.getCompletedAt()!=null)history.add(new Entry(b.getCompletedAt(),"COMPLETED",null,null));
        }
        history.sort(Comparator.comparingLong(Entry::time).reversed());
        return new Detail(id,scope==FINANCE?null:b.getFullName(),d.getDoctorId(),
            scope==FINANCE?null:d.getFirstName()+" "+d.getLastName(),s.getSlotDate(),s.getSlotTime(),
            s.getSlotId(),b.getStatus(),b.getSelectedPayment(),upcoming(b),movable(b),upcoming(b)&&eligible(b),
            scope==FINANCE?null:b.getPendingCancellationEvent(),b.getConsultationStartedAt()!=null,money,history);
    }

    @Transactional(readOnly=true)
    public List<Slot> slots(UUID id,LocalDate date) {
        var b=bookings.findById(id).orElseThrow(()->new ResponseStatusException(NOT_FOUND));
        RescheduleError.checkSource(b,clock);
        if(!movable(b))throw RescheduleError.PROPOSAL_NOT_ALLOWED.conflict();
        return db.createQuery("from AppointmentSlot s where s.doctor=:doctor and s.slotDate=:day and s.status=:status and s.closedBySchedule=false and s.atCapacity=false order by s.slotTime",AppointmentSlot.class)
            .setParameter("doctor",b.getSlot().getDoctor()).setParameter("day",date).setParameter("status",SlotStatus.AVAILABLE)
            .getResultList().stream().filter(s->date.atTime(s.getSlotTime()).isAfter(LocalDateTime.now(clock)))
            .map(s->new Slot(s.getSlotId(),s.getSlotTime())).toList();
    }

    private AppointmentBooking lock(Snapshot v,boolean moving) {
        var b=bookings.lockById(v.id()).orElseThrow(()->new ResponseStatusException(NOT_FOUND));
        if(moving){
            RescheduleError.checkSource(b,clock);
            if(!b.getSlot().getSlotId().equals(v.slotId()) || !Objects.equals(v.requestId(),b.getPendingCancellationEvent()))
                throw RescheduleError.ORIGINAL_APPOINTMENT_CHANGED.conflict();
        }
        check(b.getSlot().getSlotId().equals(v.slotId()) && Objects.equals(v.requestId(),b.getPendingCancellationEvent()));
        return b;
    }
    private AdminEvent log(AppointmentBooking b,String actor,String action,String reason) {
        var event=new AdminEvent(actor,action,b.getAppointmentId().toString(),reason);
        db.persist(event);
        return event;
    }
    private void cancel(AppointmentBooking b,Snapshot v,String actor,String reason,String action) {
        check(upcoming(b)&&eligible(b));
        if(cash(b)){
            check(v.receiptId()==null && v.expectedPaise()==null);
            visits.cancelCashByAdmin(b,reason);
        } else {
            check(v.receiptId()!=null && v.expectedPaise()!=null);
            refunds.queue(v.id(),v.receiptId(),v.expectedPaise(),reason,actor);
        }
        b.setPendingCancellationEvent(null);
        log(b,actor,action,reason);
    }

    @Transactional
    public void change(UUID id,Change c,String actor) {
        var scope=access.scope(actor);
        if(scope!=FULL && scope!=SUPPORT)throw new ResponseStatusException(FORBIDDEN);
        check(id.equals(c.visit().id()));
        var b=lock(c.visit(),c.action()==Action.MOVE);
        String reason=c.reason().strip();
        boolean pending=b.getPendingCancellationEvent()!=null;
        switch(c.action()){
            case REQUEST -> {
                check(scope==SUPPORT && !pending && upcoming(b) && eligible(b) && !cash(b));
                var event=log(b,actor,"CANCELLATION_REQUESTED",reason);
                db.flush();
                b.setPendingCancellationEvent(event.getId());
            }
            case APPROVE, DECLINE -> {
                if(scope!=FULL)throw new ResponseStatusException(FORBIDDEN);
                check(pending);
                var request=db.find(AdminEvent.class,b.getPendingCancellationEvent());
                check(request!=null && !request.getActor().equalsIgnoreCase(actor));
                if(c.action()==Action.DECLINE){
                    b.setPendingCancellationEvent(null);
                    log(b,actor,"CANCELLATION_DECLINED",reason);
                } else cancel(b,c.visit(),actor,reason,"CANCELLATION_APPROVED");
            }
            case CANCEL -> {
                if(scope!=FULL && !cash(b))throw new ResponseStatusException(FORBIDDEN);
                check(!pending);
                cancel(b,c.visit(),actor,reason,"ADMIN_CANCELLED");
            }
            case MOVE -> {
                if(!Boolean.TRUE.equals(c.confirmRequest()) || c.target()==null || c.target().isBlank())
                    throw new ResponseStatusException(BAD_REQUEST);
                if(!movable(b))throw RescheduleError.PROPOSAL_NOT_ALLOWED.conflict();
                var old=b.getSlot();
                try {
                    requests.propose(b,c.target(),actor,"ADMIN");
                } catch(IllegalArgumentException | IllegalStateException conflict) {
                    throw new ResponseStatusException(CONFLICT);
                }
                log(b,actor,"RESCHEDULE_REQUESTED",old.getSlotDate()+" "+old.getSlotTime()+" to "+
                    "proposed slot "+c.target()+" | "+reason);
            }
        }
    }

    @Transactional
    public void emergency(Emergency batch,String actor) {
        if(access.scope(actor)!=FULL)throw new ResponseStatusException(FORBIDDEN);
        var sorted=batch.visits().stream().sorted(Comparator.comparing(Snapshot::id)).toList();
        check(sorted.stream().map(Snapshot::id).distinct().count()==sorted.size());
        for(var v:sorted){
            var b=lock(v,false);
            var s=b.getSlot();
            check(batch.doctorId().equals(s.getDoctor().getDoctorId()) && batch.date().equals(s.getSlotDate())
                && b.getPendingCancellationEvent()==null);
            cancel(b,v,actor,batch.reason().strip(),"EMERGENCY_CANCELLED");
        }
        db.flush();
        schedule.emergency(batch.doctorId(),batch.date());
    }
}
