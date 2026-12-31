package com.harsh.AppointDoctor.Services;

import com.harsh.AppointDoctor.Models.AppointmentSlot;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;

@Service
@RequiredArgsConstructor
public class SlotLockService {

    private final StringRedisTemplate redisTemplate;
    private static final Duration LOCK_TTL = Duration.ofMinutes(5);

    // Pipeline existence checks so a day view does not read reservation owners.
    public java.util.Set<LocalTime> heldTimes(String doctorId, LocalDate day, java.util.List<LocalTime> times) {
        if (times.isEmpty()) return java.util.Set.of();
        var results = redisTemplate.executePipelined((org.springframework.data.redis.core.RedisCallback<Object>) connection -> {
            for (var time : times) {
                connection.keyCommands().exists(key(doctorId, day, time).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
            return null;
        });
        if(results==null || results.size()!=times.size())throw new IllegalStateException("Reservation check incomplete");
        var held = new java.util.HashSet<LocalTime>();
        for (int i=0; i<times.size(); i++) if (!Boolean.FALSE.equals(results.get(i))) held.add(times.get(i));
        return held;
    }

    public boolean lockSlot(
            String doctorId,
            LocalDate date,
            LocalTime time,
            String userEmail
    ) {
        String key = key(doctorId, date, time);
        Boolean success = redisTemplate.opsForValue()
                .setIfAbsent(key, userEmail, LOCK_TTL);
        return Boolean.TRUE.equals(success);
    }

    public boolean isLockedByUser(
            String doctorId,
            LocalDate date,
            LocalTime time,
            String userEmail
    ) {
        String val = redisTemplate.opsForValue()
                .get(key(doctorId, date, time));
        return userEmail.equals(val);
    }

    // Read the owner and expiry atomically, without renewing the reservation.
    private static final org.springframework.data.redis.core.script.DefaultRedisScript<Long> REMAINING =
            new org.springframework.data.redis.core.script.DefaultRedisScript<>(
                    "if redis.call('get',KEYS[1]) == ARGV[1] then return redis.call('pttl',KEYS[1]) end return -1",
                    Long.class);

    public long remainingMillis(AppointmentSlot slot, String owner) {
        String slotKey = key(slot.getDoctor().getDoctorId(), slot.getSlotDate(), slot.getSlotTime());
        Long ttl = redisTemplate.execute(REMAINING, java.util.List.of(slotKey), owner);
        return ttl == null ? 0 : Math.max(0, ttl);
    }

    public void releaseLock(AppointmentSlot slot, String userEmail) {

        scheduleRelease(slot,userEmail,false);
    }

    // Admin holds are created only for a single transaction and cannot be reused.
    public void releaseTemporaryHold(AppointmentSlot slot,String owner) {
        scheduleRelease(slot,owner,true);
    }

    private void scheduleRelease(AppointmentSlot slot,String userEmail,boolean onRollback) {
        String redisKey = key(
                slot.getDoctor().getDoctorId(),
                slot.getSlotDate(),
                slot.getSlotTime()
        );

        var release = new org.springframework.data.redis.core.script.DefaultRedisScript<>(
                "if redis.call('get', KEYS[1]) == ARGV[1] then return redis.call('del', KEYS[1]) end return 0",
                Long.class);
        Runnable unlock = () -> redisTemplate.execute(release, java.util.List.of(redisKey), userEmail);
        if (org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()) {
            org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                    new org.springframework.transaction.support.TransactionSynchronization() {
                        @Override
                        public void afterCompletion(int status) {
                            if (!onRollback && status != STATUS_COMMITTED) return;
                            try {
                                unlock.run();
                            } catch (org.springframework.dao.DataAccessException failure) {
                                org.slf4j.LoggerFactory.getLogger(SlotLockService.class)
                                        .warn("Lock release failed after transaction, waiting for expiry");
                            }
                        }
                    });
        } else {
            unlock.run();
        }
    }

    private String key(String doctorId, LocalDate date, LocalTime time) {
        return "slot:lock:" + doctorId + ":" + date + ":" + time;
    }
}

