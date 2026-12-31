package com.harsh.AppointDoctor.Services;

import com.harsh.AppointDoctor.Enums.AppointmentStatus;
import com.harsh.AppointDoctor.Enums.SlotStatus;
import com.harsh.AppointDoctor.Models.AppointmentBooking;
import com.harsh.AppointDoctor.Models.AppointmentSlot;
import java.time.Clock;
import java.time.LocalDateTime;

/** Stable API codes. Messages must never include patient or reservation owner data. */
public enum RescheduleError {
    ORIGINAL_APPOINTMENT_EXPIRED("The original appointment time has passed."),
    CONSULTATION_ALREADY_STARTED("The consultation has already started."),
    TARGET_SLOT_BOOKED("The selected slot has already been booked."),
    TARGET_SLOT_LOCKED("The selected slot is temporarily reserved. Choose another time or try later."),
    WALK_IN_RESCHEDULE_UNSUPPORTED("An unlinked walk-in cannot receive a rescheduling request."),
    CANCELLATION_PENDING("Cancellation is pending for this appointment."),
    RESCHEDULE_CUTOFF_PASSED("Doctors must propose changes at least three hours before the original appointment."),
    APPOINTMENT_NOT_ACTIVE("This appointment is no longer active."),
    ORIGINAL_APPOINTMENT_CHANGED("The original appointment has changed. Refresh the schedule."),
    TARGET_SLOT_UNAVAILABLE("The selected slot is unavailable. Refresh the schedule."),
    TARGET_SLOT_EXPIRED("The selected time has passed."),
    TARGET_SLOT_UNCHANGED("Choose a different appointment time."),
    TARGET_SLOT_HOLD_INVALID("Your reservation is missing or expired. Select the slot again."),
    FOLLOW_UP_WINDOW_VIOLATION("Choose a time within the agreed follow-up period."),
    PROPOSAL_EXPIRED("This rescheduling request has expired."),
    PROPOSAL_CLOSED("This rescheduling request is no longer pending."),
    PROPOSAL_NOT_ALLOWED("This appointment is not eligible for a time change.");

    private final String message;
    RescheduleError(String message){ this.message=message; }
    public Conflict conflict(){return new Conflict(this);}
    public static final class Conflict extends RuntimeException {
        public final RescheduleError code;
        private Conflict(RescheduleError code){super(code.message);this.code=code;}
    }

    static void checkSource(AppointmentBooking b,Clock clock) {
        if (WalkIn.unlinked(b.getEmail())) throw WALK_IN_RESCHEDULE_UNSUPPORTED.conflict();
        if (b.getPendingCancellationEvent()!=null || b.getStatus()==AppointmentStatus.CANCEL_PENDING)
            throw CANCELLATION_PENDING.conflict();
        if (b.getStatus()==AppointmentStatus.EXPIRED) throw ORIGINAL_APPOINTMENT_EXPIRED.conflict();
        if (b.getStatus()!=AppointmentStatus.BOOKED && b.getStatus()!=AppointmentStatus.RESCHEDULED)
            throw APPOINTMENT_NOT_ACTIVE.conflict();
        if (b.getConsultationStartedAt()!=null) throw CONSULTATION_ALREADY_STARTED.conflict();
        if (b.getEmail()==null || b.getSlot().getStatus()!=SlotStatus.BOOKED)
            throw ORIGINAL_APPOINTMENT_CHANGED.conflict();
        if (!future(b.getSlot(),clock)) throw ORIGINAL_APPOINTMENT_EXPIRED.conflict();
    }

    static void checkTarget(AppointmentBooking b,AppointmentSlot slot,Clock clock) {
        if (!b.getSlot().getDoctor().getDoctorId().equals(slot.getDoctor().getDoctorId()))
            throw TARGET_SLOT_UNAVAILABLE.conflict();
        checkOpening(slot,clock);
    }

    public static void checkOpening(AppointmentSlot slot,Clock clock) {
        if (slot.getStatus()==SlotStatus.BOOKED) throw TARGET_SLOT_BOOKED.conflict();
        if (slot.isUnavailable() || slot.getStatus()!=SlotStatus.AVAILABLE) throw TARGET_SLOT_UNAVAILABLE.conflict();
        if (!future(slot,clock)) throw TARGET_SLOT_EXPIRED.conflict();
    }

    private static boolean future(AppointmentSlot slot,Clock clock){
        return slot.getSlotDate().atTime(slot.getSlotTime()).isAfter(LocalDateTime.now(clock));
    }
}
