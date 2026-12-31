package com.harsh.AppointDoctor.Services;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.harsh.AppointDoctor.Enums.*;
import com.harsh.AppointDoctor.Models.AppointmentSlot;
import com.harsh.AppointDoctor.Models.DoctorOnboarding.*;
import com.harsh.AppointDoctor.Repo.DoctorOnboardingRepo.DoctorRepo;
import jakarta.persistence.EntityManager;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static jakarta.persistence.LockModeType.PESSIMISTIC_WRITE;
import static org.springframework.http.HttpStatus.*;

@Service
@Transactional
@RequiredArgsConstructor
public class ClinicSchedule {
    private final EntityManager db;
    private final DoctorRepo doctors;
    private final Clock clock;
    private final ObjectMapper json;
    private final NotificationService inbox;
    private final AdminAccess access;

    public enum Kind { LUNCH, TEMPORARY, EMERGENCY, HOLIDAY, VACATION, BLOCK, EXTEND, ADMIN_BLOCK }
    public record Rule(UUID id, Kind kind, LocalDate start,LocalDate end,LocalTime from,LocalTime until,Set<DayOfWeek> weekdays){
        boolean applies(LocalDate date){
            return !date.isBefore(start) && (end==null||!date.isAfter(end))
                && (weekdays.isEmpty()||weekdays.contains(date.getDayOfWeek()));
        }
        boolean closes(LocalTime time,int minutes){
            if(kind==Kind.EXTEND)return false;
            if(kind==Kind.BLOCK)return time.equals(from);
            return from==null || time.isBefore(until)&&time.plusMinutes(minutes).isAfter(from);
        }
    }
    public record Hours(Days day,LocalTime open,LocalTime close,boolean closed){}
    public record Week(List<Hours> hours,int minutes,Integer limit){}
    public record Impact(UUID appointmentId,String name,LocalDate appointmentDate,LocalTime appointmentTime,String doctorId,boolean pending,String affectedSlotId,Long rescheduleUntil){}
    public record View(Week week,List<Rule> rules,List<Impact> affected){}
    private void check(boolean ok){if(!ok)throw new ResponseStatusException(BAD_REQUEST,"Invalid availability");}
    Doctor owner(String id){
        var d=doctors.lockReview(id).orElseThrow(()->new ResponseStatusException(NOT_FOUND));
        db.refresh(d,PESSIMISTIC_WRITE);
        return d;
    }
    private DoctorClinicInfo clinic(Doctor d){
        if(d.getClinicInfos()==null)throw new ResponseStatusException(CONFLICT,"Complete clinic setup first");
        return d.getClinicInfos();
    }
    List<Rule> rules(Doctor d){
        if(d.getScheduleRules()==null)return new ArrayList<>();
        try{return new ArrayList<>(Arrays.asList(json.readValue(d.getScheduleRules(),Rule[].class)));}
        catch(java.io.IOException e){throw new IllegalStateException(e);}
    }
    private void save(Doctor d,List<Rule> rules){
        storeRules(d,rules);
        rebuild(d,14,true);
    }
    void storeRules(Doctor d,List<Rule> rules){
        try{
            String data=json.writeValueAsString(rules);
            check(data.length()<60000);
            d.setScheduleRules(data);
        }catch(java.io.IOException e){throw new IllegalStateException(e);}
    }
    public void emergency(String id,LocalDate day){
        add(id,new Rule(null,Kind.EMERGENCY,day,day,null,null,Set.of()));
    }
    public void add(String id,Rule r){
        var d=owner(id);
        check(r.kind()!=Kind.ADMIN_BLOCK&&r.kind()!=null&&r.start()!=null&&!r.start().isBefore(LocalDate.now(clock)));
        Set<DayOfWeek> days=r.weekdays()==null?Set.of():r.weekdays();
        check(r.end()==null?!days.isEmpty():!r.end().isBefore(r.start()));
        if(r.kind()==Kind.BLOCK)check(r.from()!=null&&r.start().equals(r.end()));
        else if(r.kind()==Kind.LUNCH||r.kind()==Kind.EXTEND||r.from()!=null||r.until()!=null)
            check(r.from()!=null&&r.until()!=null&&r.from().isBefore(r.until()));
        var list=rules(d);
        var rule=new Rule(UUID.randomUUID(),r.kind(),r.start(),r.end(),r.from(),r.until(),days);
        list.removeIf(x->x.end()!=null&&x.end().isBefore(LocalDate.now(clock)));
        if(list.stream().anyMatch(x->new Rule(rule.id(),x.kind(),x.start(),x.end(),x.from(),x.until(),x.weekdays()).equals(rule)))return;
        list.add(rule);
        save(d,list);
    }
    public void remove(String id,UUID key){
        var d=owner(id);
        var list=rules(d);
        check(list.removeIf(r->r.kind()!=Kind.ADMIN_BLOCK&&r.id().equals(key)));
        save(d,list);
    }
    public void week(String id,Week week){
        var d=owner(id);
        var c=clinic(d);
        check(week.hours()!=null&&week.hours().size()==7&&week.minutes()>0&&week.minutes()<=1440
            &&(week.limit()==null||week.limit()>0&&week.limit()<=1440));
        var seen=EnumSet.noneOf(Days.class);
        var rows=new ArrayList<OperationHours>();
        for(var h:week.hours()){
            check(h!=null&&h.day()!=null&&seen.add(h.day()));
            var row=new OperationHours();
            row.setDays(h.day());
            row.setIsClosedToday(h.closed());
            if(!h.closed()){
                check(h.open()!=null&&h.close()!=null&&Duration.between(h.open(),h.close()).toMinutes()>=week.minutes());
                row.setOpen(h.open().toString());
                row.setClose(h.close().toString());
            }
            rows.add(row);
        }
        c.getOperatingHours().clear();
        c.getOperatingHours().addAll(rows);
        c.setConsultationDuration(String.valueOf(week.minutes()));
        d.setDailyLimit(week.limit());
        rebuild(d,14,true);
    }
    @Transactional(readOnly=true)
    public View view(String id){
        var d=doctors.findById(id).orElseThrow();
        var c=clinic(d);
        var hours=c.getOperatingHours().stream().map(h->new Hours(h.getDays(),
            Boolean.TRUE.equals(h.getIsClosedToday())?null:LocalTime.parse(h.getOpen()),
            Boolean.TRUE.equals(h.getIsClosedToday())?null:LocalTime.parse(h.getClose()),Boolean.TRUE.equals(h.getIsClosedToday()))).toList();
        return new View(new Week(hours,Integer.parseInt(c.getConsultationDuration()),d.getDailyLimit()),rules(d),affected(id));
    }
    private List<Impact> affected(String id){
        var now=LocalDateTime.now(clock);
        return db.createQuery("""
            select a.appointmentId,a.fullName,s.slotDate,s.slotTime,a.pendingCancellationEvent,s.slotId
            from AppointmentBooking a join a.slot s where s.doctor.doctorId=:id
            and s.closedBySchedule=true and a.status in ('BOOKED','RESCHEDULED')
            and a.consultationStartedAt is null and (s.slotDate>:day or (s.slotDate=:day and s.slotTime>:now))
            order by s.slotDate,s.slotTime
            """,Object[].class).setParameter("id",id).setParameter("day",now.toLocalDate())
            .setParameter("now",now.toLocalTime()).getResultList().stream()
            .map(r->new Impact((UUID)r[0],(String)r[1],(LocalDate)r[2],(LocalTime)r[3],id,r[4]!=null,(String)r[5],
                DoctorRescheduling.deadline((LocalDate)r[2],(LocalTime)r[3],clock))).toList();
    }
    public void generate(String id,int days){
        check(days>0&&days<=366);
        var d=owner(id);
        if(d.getClinicInfos()!=null)rebuild(d,days,false);
    }
    private void window(TreeSet<LocalTime> starts,LocalTime open,LocalTime close,int minutes){
        for(var t=open;Duration.between(t,close).toMinutes()>=minutes;t=t.plusMinutes(minutes))starts.add(t);
    }
    void rebuild(Doctor d,int days,boolean alert){
        var c=d.getClinicInfos();
        int minutes=c==null?15:Integer.parseInt(c.getConsultationDuration());
        check(minutes>0&&minutes<=1440);
        var today=LocalDate.now(clock);
        var dates=new TreeSet<LocalDate>();
        today.datesUntil(today.plusDays(days)).forEach(dates::add);
        var stored=db.createQuery("""
            from AppointmentSlot s where s.doctor=:d and s.slotDate>=:today order by s.slotDate,s.slotTime
            """,AppointmentSlot.class).setParameter("d",d).setParameter("today",today)
            .setLockMode(PESSIMISTIC_WRITE).getResultList();
        Map<LocalDate,Map<LocalTime,AppointmentSlot>> existing=new HashMap<>();
        Set<String> previous=new HashSet<>();
        for(var s:stored){
            dates.add(s.getSlotDate());
            existing.computeIfAbsent(s.getSlotDate(),k->new HashMap<>()).put(s.getSlotTime(),s);
            if(s.isClosedBySchedule())previous.add(s.getSlotId());
        }
        var rules=rules(d);
        for(var date:dates){
            var active=rules.stream().filter(r->r.applies(date)).toList();
            var starts=new TreeSet<LocalTime>();
            if(c==null){
                for(var s:existing.getOrDefault(date,Map.of()).values()) starts.add(s.getSlotTime());
            }else for(var h:c.getOperatingHours()){
                if(h.getDays().name().equals(date.getDayOfWeek().name())&&!Boolean.TRUE.equals(h.getIsClosedToday()))
                    window(starts,LocalTime.parse(h.getOpen()),LocalTime.parse(h.getClose()),minutes);
            }
            for(var r:active)if(r.kind()==Kind.EXTEND)window(starts,r.from(),r.until(),minutes);
            var slots=existing.computeIfAbsent(date,k->new HashMap<>());
            var booked=slots.values().stream().filter(s->s.getStatus()==SlotStatus.BOOKED).toList();
            boolean full=d.getDailyLimit()!=null&&booked.size()>=d.getDailyLimit();
            for(var s:slots.values()){
                if(date.atTime(s.getSlotTime()).isBefore(LocalDateTime.now(clock)))continue;
                s.setClosedBySchedule(true);
                s.setDayLimit(d.getDailyLimit());
                s.setAtCapacity(full);
            }
            LocalTime nextOpen=LocalTime.MIN;
            for(var t:starts){
                if(!date.atTime(t).isAfter(LocalDateTime.now(clock)))continue;
                var slot=slots.get(t);
                int length=slot!=null&&slot.getStatus()==SlotStatus.BOOKED&&slot.getVisitMinutes()!=null?slot.getVisitMinutes():minutes;
                if(active.stream().anyMatch(r->r.closes(t,length)))continue;
                if(slot==null||slot.getStatus()!=SlotStatus.BOOKED){
                    if(t.isBefore(nextOpen))continue;
                    if(booked.stream().anyMatch(b->{
                        long delta=Duration.between(b.getSlotTime(),t).toMinutes();
                        return delta > -minutes && delta < (b.getVisitMinutes()==null?minutes:b.getVisitMinutes());
                    }))continue;
                }
                nextOpen=t.plusMinutes(length);
                if(slot==null){
                    slot=new AppointmentSlot();
                    slot.setSlotDate(date);
                    slot.setSlotTime(t);
                    slot.setDoctor(d);
                    slot.setStatus(SlotStatus.AVAILABLE);
                    db.persist(slot);
                }
                slot.setVisitMinutes(length);
                slot.setDayLimit(d.getDailyLimit());
                slot.setAtCapacity(full);
                slot.setClosedBySchedule(false);
            }
        }
        if(alert)notifyChanges(d,previous);
    }
    private void notifyChanges(Doctor d,Set<String> previous){
        var now=LocalDateTime.now(clock);
        int count=0;
        for(var b:db.createQuery("""
            select a from AppointmentBooking a join fetch a.slot s where s.doctor=:d and s.closedBySchedule=true
            and a.status in ('BOOKED','RESCHEDULED') and a.consultationStartedAt is null and s.slotDate>=:today
            """,com.harsh.AppointDoctor.Models.AppointmentBooking.class).setParameter("d",d)
            .setParameter("today",now.toLocalDate()).setLockMode(PESSIMISTIC_WRITE).getResultList()){
            var s=b.getSlot();
            if(previous.contains(s.getSlotId())||!s.getSlotDate().atTime(s.getSlotTime()).isAfter(now))continue;
            count++;
            inbox.sendNotification(b.getEmail(),"Clinic schedule changed","Your visit on "+s.getSlotDate()+" at "+s.getSlotTime()+
                " needs a new time. Contact the clinic to reschedule or cancel. Your booking is still on file.",b.getStatus(),b.getAppointmentId().toString());
        }
        if(count>0)for(String email:db.createQuery("select u.email from Users u join u.roles r where r=:role",String.class)
                .setParameter("role",Role.ADMIN).getResultList()){
            if(Set.of(AdminAccess.Scope.FULL,AdminAccess.Scope.SUPPORT).contains(access.scope(email)))
                inbox.sendNotification(email,"Clinic coverage needed",count+" visits affected by a schedule change for doctor "+d.getDoctorId()+
                    ". Review appointments.",AppointmentStatus.BOOKED,null);
        }
    }
    void refresh(AppointmentSlot slot){db.refresh(slot,PESSIMISTIC_WRITE);}
    void capacity(AppointmentSlot slot){
        if(slot.getDayLimit()==null&&!slot.isAtCapacity())return;
        db.flush();
        var day=db.createQuery("""
            select s from AppointmentSlot s where s.doctor=:doctor and s.slotDate=:day order by s.slotTime
            """,AppointmentSlot.class).setParameter("doctor",slot.getDoctor()).setParameter("day",slot.getSlotDate())
            .setLockMode(PESSIMISTIC_WRITE).getResultList();
        long used=day.stream().filter(s->s.getStatus()==SlotStatus.BOOKED).count();
        var limit=slot.getDayLimit();
        if(limit!=null&&used>limit&&slot.getStatus()==SlotStatus.BOOKED)throw new ResponseStatusException(CONFLICT,"Daily limit reached");
        for(var s:day)s.setAtCapacity(limit!=null&&used>=limit);
    }
}
