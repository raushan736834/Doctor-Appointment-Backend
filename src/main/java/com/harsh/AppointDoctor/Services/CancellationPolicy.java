package com.harsh.AppointDoctor.Services;

import com.harsh.AppointDoctor.Enums.AppointmentStatus;
import com.harsh.AppointDoctor.Models.AppointmentBooking;
import java.time.Clock;
import java.time.LocalDateTime;

final class CancellationPolicy {
    private CancellationPolicy() {}

    static boolean eligible(AppointmentBooking booking, Clock clock) {
        var slot = booking.getSlot();
        return (booking.getStatus() == AppointmentStatus.BOOKED || booking.getStatus() == AppointmentStatus.RESCHEDULED)
                && !slot.getSlotDate().atTime(slot.getSlotTime()).isBefore(LocalDateTime.now(clock).plusHours(24));
    }
}
