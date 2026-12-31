package com.harsh.AppointDoctor.Services;

import com.harsh.AppointDoctor.Repo.SlotStatisticsRepository;
import com.harsh.AppointDoctor.Repo.SlotStatisticsRepository.Day;
import java.time.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.*;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class SlotCleanupService {
    private final SlotStatisticsRepository repo;
    private final SlotStatisticsService stats;
    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final boolean enabled, dryRun;
    private final int retention, size;
    private static final long LEASE_MS=300_000;

    public SlotCleanupService(SlotStatisticsRepository repo,SlotStatisticsService stats,JdbcTemplate db,
            PlatformTransactionManager manager,Clock clinic,
            @Value("${slot.cleanup.zone:Asia/Kolkata}") String zone,
            @Value("${slot.cleanup.enabled:true}") boolean enabled,
            @Value("${slot.cleanup.dry-run:false}") boolean dryRun,
            @Value("${slot.cleanup.retention-days:1}") int retention,
            @Value("${slot.cleanup.batch-size:1000}") int size) {
        if(retention<1 || retention>36500 || size<1 || size>1000)
            throw new IllegalArgumentException("Invalid slot retention or batch size");
        this.repo=repo;this.stats=stats;this.db=db;this.clock=clinic.withZone(ZoneId.of(zone));
        this.enabled=enabled;this.dryRun=dryRun;this.retention=retention;this.size=size;
        tx=new TransactionTemplate(manager);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    public record Run(String state,long started,long finished,LocalDate cutoff,long eligible,
                      long deleted,long held,long snapshots,boolean previewOnly) {}
    public record Summary(boolean enabled,boolean dryRun,int retentionDays,String zone,LocalDate cutoff,
                          Run last,SlotStatisticsService.Preview day) {}

    LocalDate cutoff(){return LocalDate.now(clock).minusDays(retention);}

    public Summary summary(String doctor,LocalDate date){
        LocalDate cutoff=cutoff();
        var runs=db.query("""
            SELECT run_state,started_ms,finished_ms,cutoff_date,eligible_count,deleted_count,held_count,
                   snapshot_count,preview_only,lease_until FROM slot_cleanup_job WHERE job_id=1
            """,(rs,i)->new Run("RUNNING".equals(rs.getString(1)) && rs.getLong(10)<clock.millis()
                    ?"INTERRUPTED":rs.getString(1),rs.getLong(2),rs.getLong(3),rs.getObject(4,LocalDate.class),
                    rs.getLong(5),rs.getLong(6),rs.getLong(7),rs.getLong(8),rs.getBoolean(9)));
        return new Summary(enabled,dryRun,retention,clock.getZone().getId(),cutoff,
                runs.isEmpty()?null:runs.getFirst(),stats.preview(new Day(date,doctor),cutoff,size));
    }

    private boolean claim(String token,LocalDate cutoff){
        long now=clock.millis();
        if(db.update("""
            UPDATE slot_cleanup_job SET owner_id=?,run_state='RUNNING',lease_until=?,started_ms=?,finished_ms=0,
            cutoff_date=?,eligible_count=0,deleted_count=0,held_count=0,snapshot_count=0,preview_only=?
            WHERE job_id=1 AND lease_until<=?
            """,token,now+LEASE_MS,now,cutoff,dryRun,now)==1)return true;
        try {
            db.update("""
                INSERT INTO slot_cleanup_job(job_id,owner_id,run_state,lease_until,started_ms,finished_ms,
                  cutoff_date,eligible_count,deleted_count,held_count,snapshot_count,preview_only)
                VALUES(1,?,'RUNNING',?,?,0,?,0,0,0,0,?)
                """,token,now+LEASE_MS,now,cutoff,dryRun);
            return true;
        } catch(DuplicateKeyException busy){return false;}
    }

    private void finish(String token,String state){
        db.update("UPDATE slot_cleanup_job SET run_state=?,lease_until=0,finished_ms=? WHERE job_id=1 AND owner_id=?",
                state,clock.millis(),token);
    }

    // The job row stays locked through each independent batch. A replaced worker cannot commit a later batch.
    private SlotStatisticsService.Batch process(String token,Day day,LocalDate cutoff,String cursor){
        return tx.execute(status->{
            var owner=db.queryForObject("SELECT owner_id FROM slot_cleanup_job WHERE job_id=1 FOR UPDATE",String.class);
            if(!token.equals(owner))throw new IllegalStateException("Slot cleanup lease lost");
            boolean frozen=!dryRun && cursor==null && repo.freeze(day,clock.millis());
            var batch=stats.batch(day,cutoff,cursor,size,!dryRun);
            int eligible=batch.eligible().size();
            int deleted=dryRun?0:repo.remove(day,cutoff,batch.eligible());
            db.update("""
                UPDATE slot_cleanup_job SET eligible_count=eligible_count+?,deleted_count=deleted_count+?,
                    held_count=held_count+?,snapshot_count=snapshot_count+?,lease_until=? WHERE job_id=1 AND owner_id=?
                """,eligible,deleted,batch.scanned()-eligible,frozen?1:0,clock.millis()+LEASE_MS,token);
            return batch;
        });
    }

    public boolean run(){
        if(!enabled)return false;
        var cutoff=cutoff();
        String token=UUID.randomUUID().toString();
        if(!claim(token,cutoff))return false;
        try {
            Day after=null;
            while(true){
                var page=repo.days(cutoff,after);
                if(page.isEmpty())break;
                for(var day:page){
                    String cursor=null;
                    while(true){
                        var batch=process(token,day,cutoff,cursor);
                        if(batch.scanned()<size)break;
                        cursor=batch.cursor();
                    }
                    after=day;
                }
            }
            finish(token,"COMPLETED");
            return true;
        }catch(RuntimeException failure){
            finish(token,"FAILED");
            throw failure;
        }
    }
}
