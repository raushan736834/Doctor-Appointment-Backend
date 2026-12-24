package com.harsh.AppointDoctor.Controllers;

import com.harsh.AppointDoctor.DTOs.ApiResponse;
import com.harsh.AppointDoctor.Models.*;
import jakarta.persistence.*;
import com.harsh.AppointDoctor.Services.AdminAccess;
import com.harsh.AppointDoctor.Services.AdminAccess.Scope;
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

    private final AdminAccess access;
    private static final String UNRESOLVED="(p.reviewReason is not null or p.refundStatus in ('FAILED','QUEUED','INITIATED') or (p.capturedAtMs is not null and p.appointmentBooking is null and p.refundStatus<>'COMPLETED'))";

    @GetMapping("/scope")
    public ApiResponse<?> scope(Principal principal){
        return ApiResponse.success(access.scope(principal.getName()),"Permissions",200);
    }

    @GetMapping("/dashboard")
    public ApiResponse<?> dashboard(Principal principal,@RequestParam(defaultValue="7") int days) {
        if(days!=7 && days!=14 && days!=30)throw new ResponseStatusException(BAD_REQUEST);
        Scope scope=access.scope(principal.getName());
        var stats=new LinkedHashMap<String,Object>();
        if(scope!=Scope.SUPPORT){
            stats.put("unresolved",total("select count(p) from Payment p where "+UNRESOLVED));
            stats.put("paymentReviews",total("select count(p) from Payment p where p.reviewReason is not null"));
            stats.put("capturedPaise",total("select coalesce(sum(p.amountPaise),0)"+CAPTURED));
            stats.put("refundedPaise",total("select coalesce(sum(p.amountPaise),0)"+CAPTURED+" and p.refundStatus='COMPLETED'"));
        }
        if(scope==Scope.FINANCE)return ApiResponse.success(stats,"Finance",200);
        if(scope==Scope.FULL)stats.put("credentials",total("select count(c) from CredentialReview c where c.decision='PENDING'"));
        LocalDate today=LocalDate.now(clock);
        var daily=db.createQuery("""
            select a.slot.slotDate, count(a), sum(case when a.status='CANCELLED' then 1 else 0 end) from AppointmentBooking a
            where a.slot.slotDate between :start and :today
            group by a.slot.slotDate order by a.slot.slotDate
            """,Object[].class).setParameter("start",today.minusDays(days-1)).setParameter("today",today).getResultList();
        var trend=new TreeMap<LocalDate,Long>();
        var cancellations=new TreeMap<LocalDate,Long>();
        for(int i=0;i<days;i++){
            trend.put(today.minusDays(i),0L);
            cancellations.put(today.minusDays(i),0L);
        }
        for(var row:daily){
            trend.put((LocalDate)row[0],(Long)row[1]);
            cancellations.put((LocalDate)row[0],(Long)row[2]);
        }
        stats.put("cancellationTrend",cancellations);
        stats.put("patients",total("select count(distinct u.email)"+PATIENTS));
        stats.put("doctors",total("select count(d) from Doctor d where d.accountStatus='COMPLETE'"));
        stats.put("pending",total("select count(d) from Doctor d where d.accountStatus='PENDING'"));
        stats.put("appointments",total("select count(a) from AppointmentBooking a"));
        stats.put("today",trend.get(today));
        stats.put("completed",total("select count(a) from AppointmentBooking a where a.status='COMPLETED'"));
        stats.put("cancelled",total("select count(a) from AppointmentBooking a where a.status='CANCELLED'"));
        stats.put("openTickets",total("select count(c) from ContactUs c where c.resolved=false"));
        stats.put("trend",trend);
        return ApiResponse.success(stats,"Dashboard",200);
    }

    // Only fixed projections are exposed. Never serialize account or booking entities here.
    private record Report(String fields,String source,String order) {}
    private static final Map<String,Report> REPORTS=Map.of(
        "patients",new Report("distinct u.email,u.firstName,u.lastName,case when size(u.roles)>1 then 'Mixed roles' else cast(u.userStatus as string) end,u.sessionVersion",PATIENTS,"u.email"),
        "directory",new Report("d.doctorId,d.firstName,d.lastName,d.accountStatus"," from Doctor d","d.doctorId"),
        "appointments",new Report("a.appointmentId,a.slot.slotDate,a.slot.slotTime,a.slot.doctor.doctorId,a.status,a.selectedPayment,a.slot.doctor.firstName,a.slot.doctor.lastName,a.fullName,a.slot.slotId,a.pendingCancellationEvent"," from AppointmentBooking a","a.slot.slotDate desc,a.slot.slotTime desc,a.appointmentId"),
        "payments",new Report("p.orderId,p.capturedAtMs,p.amountPaise,p.refundStatus,p.refundId,b.appointmentId,b.status,p.receiptId,p.paymentId,b.selectedPayment,p.reviewReason,b.consultationStartedAt"," from Payment p left join p.appointmentBooking b","case when p.reviewReason is null then 1 else 0 end,p.capturedAtMs desc,p.receiptId"),
        "specializations",new Report("s.id,s.specialist,s.specialistOf,s.description"," from Specialist s","s.specialist,s.id"),
        "support",new Report("c.id,c.email,c.subject,c.message,c.resolved"," from ContactUs c","c.resolved,c.id desc"),
        "notifications",new Report("n.id,n.title,n.type,n.createdAt,n.isRead"," from Notification n","n.id desc"),
        "financial-audit",new Report("e.occurredAt,e.actor,e.actionName,e.targetId,e.reason"," from AdminEvent e where e.actionName in ('FULL_REFUND_REQUESTED','PAYMENT_CHECK')","e.id desc"),
        "audit-logs",new Report("e.occurredAt,e.actor,e.actionName,e.targetId,e.reason"," from AdminEvent e","e.id desc")
    );

    private static final Map<String,List<String>> TEXT=Map.of(
        "patients",List.of("u.email","concat(u.firstName,' ',u.lastName)","u.userStatus"),
        "directory",List.of("d.doctorId","concat(d.firstName,' ',d.lastName)","d.accountStatus"),
        "appointments",List.of("a.fullName","a.slot.doctor.doctorId","concat(a.slot.doctor.firstName,' ',a.slot.doctor.lastName)","a.status","a.selectedPayment"),
        "payments",List.of("p.orderId","p.paymentId","p.receiptId","p.refundId","p.refundStatus","p.reviewReason","p.doctorId"),
        "support",List.of("c.id","c.email","c.subject","c.message"),
        "specializations",List.of("s.specialist","s.specialistOf","s.description"),
        "notifications",List.of("n.title","n.type","n.id"),
        "financial-audit",List.of("e.actor","e.actionName","e.targetId","e.reason"),
        "audit-logs",List.of("e.actor","e.actionName","e.targetId","e.reason"));
    private static final Map<String,String> STATUS=Map.of("patients","u.userStatus","directory","d.accountStatus",
        "appointments","a.status","payments","p.refundStatus","support","c.resolved","notifications","n.isRead");
    private static final Map<String,String> DATES=Map.of("appointments","a.slot.slotDate","payments","p.capturedAtMs",
        "financial-audit","e.occurredAt","audit-logs","e.occurredAt","notifications","n.createdAt","directory","d.submittedAt");

    private static boolean allowed(Scope scope,String name){
        return switch(scope){
            case FULL -> true;
            case SUPPORT -> Set.of("support","patients","directory","appointments").contains(name);
            case FINANCE -> name.equals("payments") || name.equals("financial-audit");
            default -> false;
        };
    }

    // Only server-defined expressions enter the query. User values are always parameters.
    private static class Conditions {
        final List<String> terms=new ArrayList<>();
        final Map<String,Object> values=new HashMap<>();
        void add(String key,Object value,String clause){
            terms.add(clause);
            values.put(key,value);
        }
        void search(String name,String value){
            contains("term",value,TEXT.get(name));
            if((name.equals("appointments")||name.equals("payments")) && value.strip().length()==36){
                try{
                    UUID id=UUID.fromString(value.strip());
                    String alias=name.equals("appointments")?"a":"b";
                    int last=terms.size()-1;
                    terms.set(last,"("+terms.get(last)+" or "+alias+".appointmentId=:bookingId)");
                    values.put("bookingId",id);
                }catch(IllegalArgumentException ignored){ /* ordinary text */ }
            }
        }
        void contains(String key,String value,List<String> fields){
            if(value.isBlank())return;
            String clause=fields.stream().map(f->"locate(:"+key+",lower(cast("+f+" as string)))>0")
                .collect(java.util.stream.Collectors.joining(" or ","(",")"));
            add(key,value.strip().toLowerCase(Locale.ROOT),clause);
        }
        String source(String name){
            String base=REPORTS.get(name).source();
            return terms.isEmpty()?base:base+(Set.of("patients","financial-audit").contains(name)?" and ":" where ")+String.join(" and ",terms);
        }
        <T> TypedQuery<T> bind(TypedQuery<T> query){
            values.forEach(query::setParameter);
            return query;
        }
    }
    private long count(String name,Conditions conditions){
        String select=name.equals("patients")?"select count(distinct u.email)":"select count(*)";
        return conditions.bind(db.createQuery(select+conditions.source(name),Long.class)).getSingleResult();
    }

    @GetMapping("/search")
    public ApiResponse<?> search(Principal actor,@RequestParam String q){
        if(q.isBlank()||q.length()>120)throw new ResponseStatusException(BAD_REQUEST);
        var result=new TreeMap<String,Long>();
        for(String name:REPORTS.keySet()){
            if(!allowed(access.scope(actor.getName()),name))continue;
            var conditions=new Conditions();
            conditions.search(name,q);
            long hits=count(name,conditions);
            if(hits>0)result.put(name,hits);
        }
        return ApiResponse.success(result,"Matches",200);
    }

    @GetMapping("/reports/{name}")
    public ApiResponse<?> report(Principal principal,@PathVariable String name,@RequestParam(defaultValue="0") int page,
                                 @RequestParam Map<String,String> filter){
        Report report=REPORTS.get(name);
        if(report==null)throw new ResponseStatusException(NOT_FOUND);
        if(!allowed(access.scope(principal.getName()),name))throw new ResponseStatusException(FORBIDDEN);
        if(page<0||page>1000000)throw new ResponseStatusException(BAD_REQUEST);
        var conditions=new Conditions();
        for(var entry:filter.entrySet()){
            String k=entry.getKey(), value=entry.getValue().strip();
            if(value.isBlank()||k.equals("page"))continue;
            if(value.length()>255)throw new ResponseStatusException(BAD_REQUEST);
            if(k.equals("q"))conditions.search(name,value);
            else if(k.equals("status") && (name.equals("support")||name.equals("notifications"))){
                if(!Set.of("true","false").contains(value))throw new ResponseStatusException(BAD_REQUEST);
                conditions.add("flag",Boolean.valueOf(value),STATUS.get(name)+"=:flag");
            }
            else if(k.equals("status")&&STATUS.containsKey(name))
                conditions.add("state",value.toLowerCase(Locale.ROOT),"lower(cast("+STATUS.get(name)+" as string))=:state");
            else if(k.equals("approval") && name.equals("appointments") && value.equals("true"))
                conditions.terms.add("a.pendingCancellationEvent is not null and a.status in ('BOOKED','RESCHEDULED')");
            else if(k.equals("doctor")&&name.equals("appointments"))
                conditions.contains(k,value,List.of("a.slot.doctor.doctorId","concat(a.slot.doctor.firstName,' ',a.slot.doctor.lastName)"));
            else if(k.equals("doctor")&&name.equals("payments"))conditions.contains(k,value,List.of("p.doctorId"));
            else if(k.equals("payment")&&name.equals("appointments"))
                conditions.add("method",value.toUpperCase(Locale.ROOT),"upper(a.selectedPayment)=:method");
            else if(k.equals("actor")&&Set.of("audit-logs","financial-audit").contains(name))conditions.contains(k,value,List.of("e.actor"));
            else if(k.equals("action")&&Set.of("audit-logs","financial-audit").contains(name))conditions.contains(k,value,List.of("e.actionName"));
            else if(k.equals("unresolved")&&name.equals("payments")&&value.equals("true"))conditions.terms.add(UNRESOLVED);
            else if((k.equals("from")||k.equals("to"))&&DATES.containsKey(name)){
                try{
                    LocalDate day=LocalDate.parse(value);
                    boolean end=k.equals("to");
                    if(end)day=day.plusDays(1);
                    var instant=day.atStartOfDay(clock.getZone()).toInstant();
                    Object param=switch(name){
                        case "appointments" -> day;
                        case "notifications" -> Date.from(instant);
                        default -> instant.toEpochMilli();
                    };
                    conditions.add("date"+k,param,DATES.get(name)+(end?"<":">=")+":date"+k);
                }catch(DateTimeException|ArithmeticException e){throw new ResponseStatusException(BAD_REQUEST);}
            }else throw new ResponseStatusException(BAD_REQUEST);
        }
        var rows=conditions.bind(db.createQuery("select "+report.fields()+conditions.source(name)+" order by "+report.order(),Object[].class))
                .setFirstResult(page*20).setMaxResults(20).getResultList();
        return ApiResponse.success(Map.of("rows",rows,"total",count(name,conditions),"page",page),"Report",200);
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
