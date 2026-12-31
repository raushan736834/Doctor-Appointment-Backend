package com.harsh.AppointDoctor.Services;

import com.harsh.AppointDoctor.Enums.*;
import com.harsh.AppointDoctor.Models.*;
import com.harsh.AppointDoctor.Models.DoctorOnboarding.Doctor;
import com.harsh.AppointDoctor.Services.ClinicSchedule.*;
import jakarta.persistence.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.time.*;
import java.util.*;
import static org.springframework.http.HttpStatus.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly=true)
public class AdminSlots {
    private final ClinicSchedule schedule;
    private final EntityManager db;
    private final SlotLockService locks;
    private final Clock clock;

    public record Provider(String id,String name,String clinic,String city) {}
    public record Directory(List<Provider> rows,boolean more,LocalDate today,String zone) {}
    public record Item(String id,LocalTime time,Integer minutes,String state,UUID blockId) {}
    public record Day(LocalDate date,String duration,Integer limit,List<Item> slots) {}
    public record Selection(@NotBlank String id,UUID blockId) {}
    public enum Action { BLOCK, UNBLOCK }
    public record Change(@NotNull LocalDate date,@NotNull Action action,
        @NotEmpty @Size(max=48) List<@NotNull @Valid Selection> slots,
        @NotBlank @Size(max=300) String reason) {}
    public record Generation(int created,LocalDate through) {}

    public Directory search(String q,int page){
        if(page<0 || page>100000 || q.length()>100)throw new ResponseStatusException(BAD_REQUEST);
        var rows=db.createQuery("""
            select d.doctorId, d.firstName, d.lastName, c.clinicName, c.clinicCity
            from Doctor d join d.clinicInfos c where d.accountStatus='COMPLETE'
            and (:q='' or locate(lower(:q),lower(concat(coalesce(d.firstName,''),' ',coalesce(d.lastName,''),
            ' ',d.doctorId,' ',coalesce(c.clinicName,''),' ',coalesce(c.clinicCity,''))))>0)
            order by d.firstName,d.lastName,d.doctorId
            """,Object[].class).setParameter("q",q.strip()).setFirstResult(page*12).setMaxResults(13).getResultList();
        return new Directory(rows.stream().limit(12).map(r->new Provider((String)r[0],
            (Objects.toString(r[1],"")+" "+Objects.toString(r[2],"")).strip(),(String)r[3],(String)r[4])).toList(),
            rows.size()>12,LocalDate.now(clock),clock.getZone().getId());
    }

    public List<String> eligibleIds(){
        return db.createQuery("select d.doctorId from Doctor d join d.clinicInfos c where d.accountStatus='COMPLETE' order by d.doctorId",String.class).getResultList();
    }

    private Doctor approved(String id,boolean write){
        var d=write?schedule.owner(id):db.find(Doctor.class,id);
        if(d==null||d.getAccountStatus()!=AccountStatus.COMPLETE||d.getClinicInfos()==null)
            throw new ResponseStatusException(NOT_FOUND);
        return d;
    }
    private List<AppointmentSlot> rows(Doctor d,LocalDate date,boolean lock){
        var query=db.createQuery("""
            from AppointmentSlot s where s.doctor=:doctor and s.slotDate=:date order by s.slotTime
            """,AppointmentSlot.class).setParameter("doctor",d).setParameter("date",date);
        if(lock)query.setLockMode(LockModeType.PESSIMISTIC_WRITE);
        return query.getResultList();
    }
    private String state(AppointmentSlot s,UUID block){
        if(s.getStatus()==SlotStatus.BOOKED)return "BOOKED";
        if(!s.getSlotDate().atTime(s.getSlotTime()).isAfter(LocalDateTime.now(clock)))return "PAST";
        if(block!=null)return "BLOCKED";
        if(s.isClosedBySchedule())return "CLOSED";
        if(s.isAtCapacity())return "LIMIT";
        return "AVAILABLE";
    }

    public Day day(String id,LocalDate date){
        var d=approved(id,false);
        Map<LocalTime,UUID> blocks=new HashMap<>();
        for(var r:schedule.rules(d))if(r.kind()==Kind.ADMIN_BLOCK && r.start().equals(date))blocks.put(r.from(),r.id());
        var daily=rows(d,date,false);
        var times=daily.stream().filter(s->state(s,blocks.get(s.getSlotTime())).equals("AVAILABLE"))
            .map(AppointmentSlot::getSlotTime).toList();
        var held=locks.heldTimes(id,date,times);
        var items=daily.stream().map(s->{
            var block=blocks.get(s.getSlotTime());
            var state=state(s,block);
            if(state.equals("AVAILABLE") && held.contains(s.getSlotTime()))state="HELD";
            return new Item(s.getSlotId(),s.getSlotTime(),s.getVisitMinutes(),state,block);
        }).toList();
        return new Day(date,d.getClinicInfos().getConsultationDuration(),d.getDailyLimit(),items);
    }

    private long count(Doctor d,LocalDate today,LocalDate through){
        return db.createQuery("select count(s) from AppointmentSlot s where s.doctor=:d and s.slotDate between :a and :b",Long.class)
            .setParameter("d",d).setParameter("a",today).setParameter("b",through).getSingleResult();
    }

    @Transactional
    public Generation generate(String actor,String id,int days){
        if(days<1||days>30)throw new ResponseStatusException(BAD_REQUEST);
        var d=approved(id,true);
        var today=LocalDate.now(clock);
        var through=today.plusDays(days-1);
        long before=count(d,today,through);
        schedule.rebuild(d,days,false);
        int added=Math.toIntExact(count(d,today,through)-before);
        db.persist(new AdminEvent(actor,"SLOTS_GENERATED",id,days+" days through "+through+", "+added+" created"));
        return new Generation(added,through);
    }

    @Transactional
    public void change(String actor,String id,Change input){
        var d=approved(id,true);
        var rules=schedule.rules(d);
        var date=input.date();
        rules.removeIf(r->r.end()!=null && r.end().isBefore(LocalDate.now(clock)));
        var selected=new HashMap<String,Selection>();
        for(var item:input.slots())if(selected.put(item.id(),item)!=null)throw new ResponseStatusException(BAD_REQUEST);
        boolean blocking=input.action()==Action.BLOCK;
        for(var s:rows(d,date,true)){
            var item=selected.remove(s.getSlotId());
            if(item==null)continue;
            var time=s.getSlotTime();
            var block=rules.stream().filter(r->r.kind()==Kind.ADMIN_BLOCK && r.start().equals(date)
                && r.from().equals(time)).findFirst().orElse(null);
            var key=block==null?null:block.id();
            if(!Objects.equals(item.blockId(),key)||!state(s,key).equals(blocking?"AVAILABLE":"BLOCKED"))
                throw new ResponseStatusException(CONFLICT);
            String owner="admin-slot:"+UUID.randomUUID();
            if(!locks.lockSlot(id,date,time,owner))throw RescheduleError.TARGET_SLOT_LOCKED.conflict();
            locks.releaseTemporaryHold(s,owner);
            if(blocking){
                int minutes=s.getVisitMinutes()==null?Integer.parseInt(d.getClinicInfos().getConsultationDuration()):s.getVisitMinutes();
                var end=time.plusMinutes(minutes);
                if(!end.isAfter(time))throw new ResponseStatusException(CONFLICT);
                rules.add(new Rule(UUID.randomUUID(),Kind.ADMIN_BLOCK,date,date,time,end,Set.of()));
            }else rules.remove(block);
            db.persist(new AdminEvent(actor,blocking?"SLOT_BLOCKED":"SLOT_UNBLOCKED",item.id(),input.reason().strip()));
        }
        if(!selected.isEmpty())throw new ResponseStatusException(CONFLICT);
        schedule.storeRules(d,rules);
        schedule.rebuild(d,0,false);
    }
}
