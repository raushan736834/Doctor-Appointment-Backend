package com.harsh.AppointDoctor.Repo;

import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class SlotStatisticsRepository {
    private final NamedParameterJdbcTemplate jdbc;
    public record Day(LocalDate date,String doctor) {
        public Map<String,Object> args(){return Map.of("day",date,"doctor",doctor);}
    }
    public record Totals(int generated,int booked,int closed,int limited,int deleted,long capturedMs) {}
    public record Candidate(String id, LocalTime time) {}

    // Reuse the same predicates for preview, candidate selection and the final guarded delete.
    private static final String SAFE = """
        status='AVAILABLE' AND slot_date < :cutoff
        AND NOT EXISTS (SELECT 1 FROM appointment_booking b WHERE b.slot_id=appointment_slot.slot_id)
        AND NOT EXISTS (SELECT 1 FROM payment p WHERE p.checkout_slot=appointment_slot.slot_id)
        AND NOT EXISTS (SELECT 1 FROM visit_change_request r WHERE r.original_slot=appointment_slot.slot_id)
        AND NOT EXISTS (SELECT 1 FROM visit_change_request r WHERE r.proposed_slot=appointment_slot.slot_id)
        """;

    public List<Day> days(LocalDate cutoff,Day cursor) {
        var args=new HashMap<String,Object>();
        args.put("cutoff",cutoff);
        if(cursor!=null)args.putAll(cursor.args());
        String after=cursor==null?"":" AND (slot_date>:day OR (slot_date=:day AND doctor_id>:doctor)) ";
        return jdbc.query("""
            SELECT DISTINCT slot_date,doctor_id FROM appointment_slot WHERE slot_date<:cutoff
            """+after+"""
            AND (NOT EXISTS (SELECT 1 FROM daily_slot_statistics d
                WHERE d.slot_date=appointment_slot.slot_date AND d.doctor_id=appointment_slot.doctor_id)
                OR (
            """+SAFE+")) ORDER BY slot_date,doctor_id LIMIT 100",args,
            (rs,i)->new Day(rs.getDate(1).toLocalDate(),rs.getString(2)));
    }

    public Optional<Totals> snapshot(Day day){
        return jdbc.query("""
            SELECT generated_count, booked, closed_count, capacity_count, deleted_count, captured_ms
            FROM daily_slot_statistics WHERE doctor_id=:doctor AND slot_date=:day
            """,day.args(),(rs,i)->new Totals(rs.getInt(1),rs.getInt(2),rs.getInt(3),
                rs.getInt(4),rs.getInt(5),rs.getLong(6))).stream().findFirst();
    }

    public Totals live(Day day){
        return jdbc.queryForObject("""
            SELECT COUNT(*), SUM(CASE WHEN status='BOOKED' THEN 1 ELSE 0 END),
              SUM(CASE WHEN status='AVAILABLE' AND closed_by_schedule=TRUE THEN 1 ELSE 0 END),
              SUM(CASE WHEN status='AVAILABLE' AND closed_by_schedule=FALSE AND at_capacity=TRUE THEN 1 ELSE 0 END)
            FROM appointment_slot WHERE doctor_id=:doctor AND slot_date=:day
            """,day.args(),(rs,i)->new Totals(rs.getInt(1),rs.getInt(2),rs.getInt(3),rs.getInt(4),0,0));
    }

    public boolean freeze(Day day,long now){
        if(snapshot(day).isPresent())return false;
        var t=live(day);
        if(t.generated()==0)return false;
        var args=new HashMap<>(day.args());
        args.putAll(Map.of("id",UUID.randomUUID().toString(),"total",t.generated(),"booked",t.booked(),
                "closed",t.closed(),"limited",t.limited(),"now",now));
        jdbc.update("""
            INSERT INTO daily_slot_statistics
              (id,doctor_id,slot_date,generated_count,booked,closed_count,capacity_count,deleted_count,captured_ms)
            VALUES (:id,:doctor,:day,:total,:booked,:closed,:limited,0,:now)
            """,args);
        return true;
    }

    public List<Candidate> candidates(Day day,LocalDate cutoff,String last,int size,boolean lock){
        var args=new HashMap<>(day.args());
        args.putAll(Map.of("cutoff",cutoff,"size",size));
        if(last!=null)args.put("last",last);
        return jdbc.query("SELECT slot_id,slot_time FROM appointment_slot WHERE doctor_id=:doctor AND slot_date=:day AND "
                +SAFE+(last==null?"":" AND slot_id>:last")+" ORDER BY slot_id LIMIT :size"+(lock?" FOR UPDATE":""),
                args,(rs,i)->new Candidate(rs.getString(1),rs.getObject(2,LocalTime.class)));
    }

    public int remove(Day day,LocalDate cutoff,List<String> ids){
        if(ids.isEmpty())return 0;
        var args=new HashMap<>(day.args());
        args.putAll(Map.of("cutoff",cutoff,"ids",ids));
        int count=jdbc.update("DELETE FROM appointment_slot WHERE doctor_id=:doctor AND slot_date=:day AND slot_id IN (:ids) AND "+SAFE,args);
        args.put("count",count);
        if(jdbc.update("""
            UPDATE daily_slot_statistics SET deleted_count=deleted_count+:count
            WHERE doctor_id=:doctor AND slot_date=:day
            """,args)!=1)throw new IllegalStateException("Missing daily snapshot");
        return count;
    }
}
