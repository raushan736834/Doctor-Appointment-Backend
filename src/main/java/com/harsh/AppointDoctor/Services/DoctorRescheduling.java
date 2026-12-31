package com.harsh.AppointDoctor.Services;

import java.time.*;

final class DoctorRescheduling {
    private DoctorRescheduling() {}

    // The deadline applies when the doctor proposes a change to the current booking.
    static Long deadline(LocalDate day, LocalTime time, Clock clock) {
        Instant cutoff = day.atTime(time).atZone(clock.getZone()).toInstant().minus(Duration.ofHours(3));
        return clock.instant().isAfter(cutoff) ? null : cutoff.toEpochMilli();
    }
}
