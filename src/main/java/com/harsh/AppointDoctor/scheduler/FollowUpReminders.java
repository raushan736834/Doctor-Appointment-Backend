package com.harsh.AppointDoctor.scheduler;

import com.harsh.AppointDoctor.Services.FollowUps;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
public class FollowUpReminders {
    private final FollowUps followUps;

    @Scheduled(fixedDelay = 300000, initialDelay = 30000)
    public void run() {
        for (var id : followUps.bookedDue()) {
            try {
                followUps.remindBooked(id);
            } catch (RuntimeException failure) {
                log.warn("Booked reminder will retry ({})", failure.getClass().getSimpleName());
            }
        }
        for (var id : followUps.due()) {
            try {
                followUps.remind(id);
            } catch (RuntimeException failure) {
                log.warn("Follow-up reminder will retry ({})", failure.getClass().getSimpleName());
            }
        }
    }
}
