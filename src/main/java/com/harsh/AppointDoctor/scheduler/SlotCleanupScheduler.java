package com.harsh.AppointDoctor.scheduler;

import com.harsh.AppointDoctor.Services.SlotCleanupService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@Slf4j
@RequiredArgsConstructor
public class SlotCleanupScheduler {
    private final SlotCleanupService cleanup;

    @org.springframework.context.annotation.Bean
    public static org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler slotCleanupTimer(){
        var timer=new org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler();
        timer.setThreadNamePrefix("slot-cleanup-");
        return timer;
    }

    @Scheduled(scheduler="slotCleanupTimer",cron="${slot.cleanup.cron:0 0 3 * * *}",zone="${slot.cleanup.zone:Asia/Kolkata}")
    public void clean(){
        try {
            if(cleanup.run())log.info("Slot cleanup completed");
        }catch(RuntimeException failure){
            log.error("Slot cleanup stopped. Check job status and database/Redis health ({})",failure.getClass().getSimpleName());
        }
    }
}
