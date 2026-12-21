package com.harsh.AppointDoctor.scheduler;

import com.harsh.AppointDoctor.Services.BroadcastService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@Slf4j
@RequiredArgsConstructor
public class BroadcastWorker {
    private final BroadcastService service;

    @Scheduled(fixedDelayString="${broadcast.interval-ms:3000}",initialDelayString="${broadcast.interval-ms:3000}")
    public void process(){
        for(String id:service.pending()){
            try { service.deliver(id); }
            catch(RuntimeException failure){ log.error("Broadcast {} batch rolled back, will retry",id,failure); }
        }
    }

    @Scheduled(fixedDelay=60000)
    public void cleanup(){service.expire();}
}
