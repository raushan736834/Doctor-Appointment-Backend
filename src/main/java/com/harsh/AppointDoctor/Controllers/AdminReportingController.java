package com.harsh.AppointDoctor.Controllers;

import com.harsh.AppointDoctor.DTOs.ApiResponse;
import com.harsh.AppointDoctor.Models.*;
import jakarta.persistence.*;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.security.Principal;
import java.time.*;
import java.util.*;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/admin")
@RequiredArgsConstructor
@Transactional(readOnly=true)
public class AdminReportingController {
    private final EntityManager db;
    private final Clock clock;
    private final com.harsh.AppointDoctor.Services.PaymentReconciler reconciler;
    private final org.springframework.transaction.support.TransactionTemplate tx;

    @PostMapping("/payments/{receipt}/reconcile")
    @Transactional(propagation=org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    public ApiResponse<?> reconcile(@PathVariable String receipt,Principal actor) {
        if (!reconciler.reconcile(receipt,true)) throw new ResponseStatusException(CONFLICT);
        tx.executeWithoutResult(status -> db.persist(new AdminEvent(actor.getName(),"PAYMENT_CHECK",receipt)));
        return ApiResponse.success(true,"Check finished",200);
    }

    private static final String PATIENTS = " from Users u join u.roles r where r=com.harsh.AppointDoctor.Enums.Role.USER";
    private static final String CAPTURED = " from Payment p where p.paymentId is not null and p.capturedAtMs is not null";
    private long total(String query) {
        return db.createQuery(query,Long.class).getSingleResult();
    }

    @GetMapping("/dashboard")
    public ApiResponse<?> dashboard() {
        LocalDate today=LocalDate.now(clock);
        var daily=db.createQuery("""
            select a.slot.slotDate, count(a) from AppointmentBooking a
            where a.slot.slotDate between :start and :today
            group by a.slot.slotDate order by a.slot.slotDate
            """,Object[].class).setParameter("start",today.minusDays(6)).setParameter("today",today).getResultList();
        var trend=new TreeMap<LocalDate,Long>();
        for(int i=0;i<7;i++) trend.put(today.minusDays(i),0L);
        for(var row:daily) trend.put((LocalDate)row[0],(Long)row[1]);
        var stats=new LinkedHashMap<String,Object>();
        stats.put("patients",total("select count(distinct u.email)"+PATIENTS));
        stats.put("doctors",total("select count(d) from Doctor d where d.accountStatus='COMPLETE'"));
        stats.put("pending",total("select count(d) from Doctor d where d.accountStatus='PENDING'"));
        stats.put("appointments",total("select count(a) from AppointmentBooking a"));
        stats.put("today",trend.get(today));
        stats.put("completed",total("select count(a) from AppointmentBooking a where a.status='COMPLETED'"));
        stats.put("cancelled",total("select count(a) from AppointmentBooking a where a.status='CANCELLED'"));
        stats.put("openTickets",total("select count(c) from ContactUs c where c.resolved=false"));
        stats.put("paymentReviews",total("select count(p) from Payment p where p.reviewReason is not null"));
        stats.put("capturedPaise",total("select coalesce(sum(p.amountPaise),0)"+CAPTURED));
        stats.put("refundedPaise",total("select coalesce(sum(p.amountPaise),0)"+CAPTURED+" and p.refundStatus='COMPLETED'"));
        stats.put("trend",trend);
        return ApiResponse.success(stats,"Dashboard",200);
    }

    // Only fixed projections are exposed. Never serialize account or booking entities here.
    private record Report(String fields,String source,String order) {}
    private static final Map<String,Report> REPORTS=Map.of(
        "patients",new Report("distinct u.email,u.firstName,u.lastName,case when size(u.roles)>1 then 'Mixed roles' else cast(u.userStatus as string) end,u.sessionVersion",PATIENTS,"u.email"),
        "directory",new Report("d.doctorId,d.firstName,d.lastName,d.accountStatus"," from Doctor d","d.doctorId"),
        "appointments",new Report("a.appointmentId,a.slot.slotDate,a.slot.slotTime,a.slot.doctor.doctorId,a.status,a.selectedPayment"," from AppointmentBooking a","a.slot.slotDate desc,a.slot.slotTime desc,a.appointmentId"),
        "payments",new Report("p.orderId,p.capturedAtMs,p.amountPaise,p.refundStatus,p.refundId,b.appointmentId,b.status,p.receiptId,p.paymentId,b.selectedPayment,p.reviewReason"," from Payment p left join p.appointmentBooking b","case when p.reviewReason is null then 1 else 0 end,p.capturedAtMs desc,p.receiptId"),
        "specializations",new Report("s.id,s.specialist,s.specialistOf,s.description"," from Specialist s","s.specialist,s.id"),
        "support",new Report("c.id,c.email,c.subject,c.message,c.resolved"," from ContactUs c","c.resolved,c.id desc"),
        "notifications",new Report("n.id,n.title,n.type,n.createdAt,n.isRead"," from Notification n","n.id desc"),
        "audit-logs",new Report("e.occurredAt,e.actor,e.actionName,e.targetId,e.reason"," from AdminEvent e","e.id desc")
    );

    @GetMapping("/reports/{name}")
    public ApiResponse<?> report(@PathVariable String name,@RequestParam(defaultValue="0") int page) {
        Report report=REPORTS.get(name);
        if(report==null) throw new ResponseStatusException(NOT_FOUND);
        if(page<0 || page>1000000) throw new ResponseStatusException(BAD_REQUEST);
        long count=total((name.equals("patients")?"select count(distinct u.email)":"select count(*)")+report.source());
        var rows=db.createQuery("select "+report.fields()+report.source()+" order by "+report.order(),Object[].class)
                .setFirstResult(page*20).setMaxResults(20).getResultList();
        return ApiResponse.success(Map.of("rows",rows,"total",count,"page",page),"Report",200);
    }

    @PutMapping("/support/{id}")
    @Transactional
    public ApiResponse<?> resolve(@PathVariable int id,@RequestParam boolean resolved,Principal actor) {
        var ticket=db.find(ContactUs.class,id,LockModeType.PESSIMISTIC_WRITE);
        if(ticket==null) throw new ResponseStatusException(NOT_FOUND);
        if(ticket.isResolved()!=resolved) {
            ticket.setResolved(resolved);
            db.persist(new AdminEvent(actor.getName(),resolved?"SUPPORT_RESOLVED":"SUPPORT_REOPENED",String.valueOf(id)));
        }
        return ApiResponse.success(resolved,"Ticket saved",200);
    }
}
