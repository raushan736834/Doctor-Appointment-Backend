package com.harsh.AppointDoctor.Services;

import com.harsh.AppointDoctor.Enums.SlotStatus;
import com.harsh.AppointDoctor.Models.AppointmentBooking;
import com.harsh.AppointDoctor.Models.AppointmentSlot;
import jakarta.validation.constraints.*;
import java.time.*;
import java.util.*;

public final class WalkIn {
    private WalkIn() {}

    public record Intake(@NotNull UUID requestId, @NotBlank @Size(max=100) @Pattern(regexp="[^\\p{Cntrl}]+") String name,
                         @Pattern(regexp="[0-9]{7,15}") String phone, @NotBlank String slot,
                         @NotNull LocalDate date, @NotNull LocalTime time, @NotNull @Positive Integer fee,
                         @AssertTrue boolean consent) {
        String key(String actor, String doctor, Long clinic) {
            String seed=actor+"\n"+doctor+"\n"+clinic+"\n"+requestId;
            return "desk-"+UUID.nameUUIDFromBytes(seed.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }

        boolean matches(AppointmentBooking b) {
            var s=b.getSlot();
            return unlinked(b.getEmail()) && name.strip().equals(b.getFullName()) && Objects.equals(phone,b.getPhone())
                && fee.equals(b.getAgreedFee()) && slot.equals(s.getSlotId()) && date.equals(s.getSlotDate())
                && time.equals(s.getSlotTime());
        }

        boolean available(AppointmentSlot s, String doctor, int currentFee, Clock clock) {
            var now=LocalDateTime.now(clock);
            return date.equals(now.toLocalDate()) && time.isAfter(now.toLocalTime()) && fee==currentFee
                && s.getDoctor().getDoctorId().equals(doctor) && s.getSlotDate().equals(date)
                && s.getSlotTime().equals(time) && !s.isUnavailable() && s.getStatus()==SlotStatus.AVAILABLE;
        }
    }

    // The existing chart joins use an owner key. This namespace cannot be a login email.
    static String newOwner() { return "walk-in:"+UUID.randomUUID(); }
    static boolean unlinked(String owner) { return owner!=null && owner.startsWith("walk-in:") && !owner.contains("@"); }

    public record Ticket(UUID appointmentId, Integer token, LocalTime time, String status, boolean replay) {}
}
