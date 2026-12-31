package com.harsh.AppointDoctor.Services;

import com.harsh.AppointDoctor.Enums.*;
import com.harsh.AppointDoctor.Models.*;
import com.harsh.AppointDoctor.Models.FollowUp.Policy;
import com.harsh.AppointDoctor.Repo.*;
import jakarta.persistence.*;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@Service
@Transactional
@RequiredArgsConstructor
public class FollowUps {
    private final AppointmentBookingRepo visits;
    private final AppointmentSlotRepo slots;
    private final UserAppointmentService bookings;
    private final Consultations consultations;
    private final NotificationService notifications;
    private final ConsultationLog audit;
    private final EntityManager db;
    private final Clock clock;

    public record Recommendation(long revision, LocalDate dueDate, LocalDate validUntil,
                                 Policy policy, int discount, Integer expectedBaseFee) {}
    public record Confirmation(long revision, String slotId, LocalDate day, LocalTime time,
                               Integer fee, boolean confirmed) {}
    public record Option(String id, LocalTime time) {}
    public record View(long revision, String state, String patient, LocalDate today, String zone,
                       LocalDate dueDate, LocalDate validUntil, Policy policy, int discount,
                       Integer baseFee, int fee, UUID bookingId, LocalDate day, LocalTime time) {}

    static int price(int base, Policy policy, int discount) {
        if (base < 0 || policy == null || (policy == Policy.DISCOUNT
                ? discount < 1 || discount > 99 : discount != 0)) {
            throw new ResponseStatusException(BAD_REQUEST, "Invalid fee policy");
        }
        return switch (policy) {
            case FREE -> 0;
            case REGULAR -> base;
            case DISCOUNT -> Math.max(1, Math.toIntExact((base * (100L - discount) + 50) / 100));
        };
    }

    private AppointmentBooking source(UUID id, Authentication actor, boolean doctor, boolean lock) {
        var visit = (lock ? visits.lockById(id) : visits.findById(id))
            .orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
        if (doctor) consultations.open(id, actor);
        else if (!actor.getName().equals(visit.getEmail())) {
            audit.denied(id, actor.getName());
            throw new ResponseStatusException(NOT_FOUND);
        }
        if (visit.getStatus() != AppointmentStatus.COMPLETED || visit.getPatientIdentityId() == null)
            throw new ResponseStatusException(CONFLICT, "Complete the consultation first");
        return visit;
    }

    private FollowUp plan(UUID id, boolean lock) {
        var existing = db.find(FollowUp.class, id, lock ? LockModeType.PESSIMISTIC_WRITE : LockModeType.NONE);
        if (existing != null) return existing;
        var fresh = new FollowUp();
        fresh.sourceId = id;
        return fresh;
    }

    private Integer regularFee(AppointmentBooking visit) {
        var profile = visit.getSlot().getDoctor().getProfessional();
        return profile == null ? null : profile.getConsultationFees();
    }

    private View view(AppointmentBooking visit, FollowUp plan) {
        var today = LocalDate.now(clock);
        var child = plan.bookingId == null ? null : visits.findById(plan.bookingId).orElseThrow();
        var slot = child == null ? null : child.getSlot();
        String state = "NONE";
        if (child != null) {
            state = child.getConsultationStatus() == ConsultationStatus.NO_SHOW
                ? "NO_SHOW" : child.getStatus().name();
        } else if (plan.dueDate != null) {
            state = today.isAfter(plan.validUntil) ? "EXPIRED" : "RECOMMENDED";
        }
        return new View(plan.revision, state, visit.getFullName(), today, clock.getZone().getId(),
            plan.dueDate, plan.validUntil, plan.policy, plan.discount, regularFee(visit), plan.fee,
            plan.bookingId, slot == null ? null : slot.getSlotDate(), slot == null ? null : slot.getSlotTime());
    }

    public View get(UUID id, Authentication actor, boolean doctor) {
        var visit = source(id, actor, doctor, false);
        return view(visit, plan(id, false));
    }

    public View recommend(UUID id, Authentication actor, Recommendation input) {
        var visit = source(id, actor, true, true);
        var plan = plan(id, true);
        if (input.revision() != plan.revision || plan.bookingId != null)
            throw new ResponseStatusException(CONFLICT, "Follow-up already changed");
        var today = LocalDate.now(clock);
        if (input.dueDate() == null) {
            if (plan.dueDate == null) return view(visit, plan);
            plan.policy = null;
            plan.discount = plan.fee = 0;
            plan.dueDate = plan.validUntil = plan.reminderOn = null;
        } else {
            if (!input.dueDate().isAfter(today) || input.validUntil() == null
                || input.validUntil().isBefore(input.dueDate()))
                throw new ResponseStatusException(BAD_REQUEST, "Choose a future follow-up window");
            Integer base = regularFee(visit);
            if (base == null || !base.equals(input.expectedBaseFee()) || base <= 0 && input.policy() != Policy.FREE)
                throw new ResponseStatusException(CONFLICT, "Review the current consultation fee");
            plan.fee = price(base, input.policy(), input.discount());
            plan.policy = input.policy();
            plan.discount = input.discount();
            plan.dueDate = input.dueDate();
            plan.validUntil = input.validUntil();
            plan.reminderOn = plan.dueDate.minusDays(1);
            if (!plan.reminderOn.isAfter(today)) plan.reminderOn = plan.dueDate;
        }
        if (plan.revision == 0) db.persist(plan);
        plan.revision++;
        audit.write(id, actor.getName(), plan.dueDate == null ? "FOLLOW_UP_WITHDRAW" : "FOLLOW_UP_RECOMMEND");
        notifyOwner(visit, plan.dueDate == null ? "Follow-up withdrawn" : "Follow-up recommended",
            plan.dueDate == null ? "Your doctor withdrew the follow-up recommendation." :
            "Choose a slot from " + plan.dueDate + " through " + plan.validUntil
            + " in My Appointments. Confirm to book.");
        return view(visit, plan);
    }

    private void notifyOwner(AppointmentBooking visit, String title, String message) {
        notifications.sendNotification(visit.getEmail(), title, message, visit.getStatus(),
            visit.getAppointmentId().toString());
    }

    private void checkDate(FollowUp plan, LocalDate date) {
        if (plan.bookingId != null || plan.dueDate == null || date == null
            || date.isBefore(LocalDate.now(clock)) || date.isBefore(plan.dueDate) || date.isAfter(plan.validUntil))
            throw new ResponseStatusException(CONFLICT, "Follow-up unavailable for that date");
    }

    public List<Option> options(UUID id, Authentication actor, LocalDate day) {
        var visit = source(id, actor, false, false);
        checkDate(plan(id, false), day);
        var now = LocalDateTime.now(clock);
        return slots.findAvailableSlots(visit.getSlot().getDoctor().getDoctorId(), day, now.toLocalDate(), now.toLocalTime())
            .stream().sorted(Comparator.comparing(AppointmentSlot::getSlotTime))
            .map(s -> new Option(s.getSlotId(), s.getSlotTime())).toList();
    }

    public View confirm(UUID id, Authentication actor, Confirmation input) {
        if (!input.confirmed() || input.slotId() == null || input.time() == null)
            throw new ResponseStatusException(BAD_REQUEST, "Explicit confirmation required");
        var visit = source(id, actor, false, true);
        var plan = plan(id, true);
        if (plan.revision != input.revision() || !Objects.equals(plan.fee, input.fee()))
            throw new ResponseStatusException(CONFLICT, "Review the updated terms");
        if (plan.bookingId != null) {
            var prior = visits.findById(plan.bookingId).orElseThrow().getSlot();
            if (prior.getSlotId().equals(input.slotId()) && prior.getSlotDate().equals(input.day())
                    && prior.getSlotTime().equals(input.time())) return view(visit, plan);
            throw new ResponseStatusException(CONFLICT, "Follow-up already booked");
        }
        checkDate(plan, input.day());
        var slot = slots.lockById(input.slotId()).orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
        db.refresh(slot, LockModeType.PESSIMISTIC_WRITE);
        var doctor = slot.getDoctor();
        if (!doctor.getDoctorId().equals(visit.getSlot().getDoctor().getDoctorId())
            || doctor.getAccountStatus() != AccountStatus.COMPLETE || doctor.getProfessional() == null
            || slot.getStatus() != SlotStatus.AVAILABLE || slot.isUnavailable()
            || !input.day().equals(slot.getSlotDate()) || !input.time().equals(slot.getSlotTime())
            || !input.day().atTime(input.time()).isAfter(LocalDateTime.now(clock)))
            throw new ResponseStatusException(CONFLICT, "Slot no longer available");
        var child = bookings.bookReturn(visit, slot, plan);
        plan.bookingId = child.getAppointmentId();
        plan.reminderOn = null;
        audit.write(id, actor.getName(), "FOLLOW_UP_CONFIRMED");
        return view(visit, plan);
    }

    public List<UUID> bookedDue() {
        return db.createQuery("""
            select b.appointmentId from AppointmentBooking b where b.followUpReminder <= :today
            order by b.followUpReminder, b.appointmentId
            """, UUID.class).setParameter("today", LocalDate.now(clock)).setMaxResults(100).getResultList();
    }

    public void remindBooked(UUID id) {
        var visit = visits.lockById(id).orElseThrow();
        var now = LocalDateTime.now(clock);
        var slot = visit.getSlot();
        if (visit.getFollowUpReminder() == null || visit.getFollowUpReminder().isAfter(now.toLocalDate())) return;
        if ((visit.getStatus() == AppointmentStatus.BOOKED || visit.getStatus() == AppointmentStatus.RESCHEDULED)
                && slot.getSlotDate().atTime(slot.getSlotTime()).isAfter(now)) {
            notifyOwner(visit, "Upcoming follow-up", "Your visit is scheduled for " + slot.getSlotDate()
                + " at " + slot.getSlotTime() + " (" + clock.getZone() + ").");
        }
        visit.setFollowUpReminder(null);
    }

    public List<UUID> due() {
        return db.createQuery("""
            select f.sourceId from FollowUp f where f.reminderOn <= :today
            order by f.reminderOn, f.sourceId
            """, UUID.class).setParameter("today", LocalDate.now(clock)).setMaxResults(100).getResultList();
    }

    public void remind(UUID id) {
        var plan = plan(id, true);
        var today = LocalDate.now(clock);
        if (plan.reminderOn == null || plan.reminderOn.isAfter(today)) return;
        if (plan.bookingId == null && !today.isAfter(plan.validUntil)) {
            var visit = visits.findById(id).orElseThrow();
            notifyOwner(visit, "Follow-up reminder", "Your doctor recommended a follow-up by "
                + plan.validUntil + ". Open My Appointments to choose a slot.");
        }
        plan.reminderOn = null;
    }
}
