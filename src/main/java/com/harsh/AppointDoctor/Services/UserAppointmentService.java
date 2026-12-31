package com.harsh.AppointDoctor.Services;

import com.harsh.AppointDoctor.DTOs.UserAppointmentResponse;
import com.harsh.AppointDoctor.Enums.AppointmentStatus;
import com.harsh.AppointDoctor.Enums.SlotStatus;
import com.harsh.AppointDoctor.Models.*;
import com.harsh.AppointDoctor.Repo.AppointmentBookingRepo;
import com.harsh.AppointDoctor.Repo.AppointmentSlotRepo;
import com.harsh.AppointDoctor.events.AppointmentBookingEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.harsh.AppointDoctor.Enums.AppointmentFilter;
import org.springframework.data.domain.*;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class UserAppointmentService {

    private final java.time.Clock clock;
    private final AppointmentBookingRepo appointmentRepo;
    private final ApplicationEventPublisher eventPublisher;
    private final AppointmentSlotRepo slotRepo;
    private final ClinicSchedule schedule;
    private final PatientIdentities identities;
    private final SlotLockService lockService;
    private final com.harsh.AppointDoctor.Repo.PaymentRepository payments;

    public enum Stage { AWAITING_CHECKOUT, PAYMENT_PENDING, BOOKING_CONFIRMED, BOOKING_FAILED, SESSION_EXPIRED }
    public record CheckoutStatus(String slotId, Stage state, long remainingMs) {}

    @Transactional(readOnly = true)
    public CheckoutStatus checkoutStatus(String slotId, long started, String owner) {
        long now = clock.millis();
        if (started <= 0 || started > now + 5000 || slotId.isBlank() || slotId.length() > 255)
            throw new IllegalArgumentException("Invalid reservation");
        if (appointmentRepo.existsBySlot_SlotIdAndEmailAndStatusIn(slotId, owner,
                List.of(AppointmentStatus.BOOKED, AppointmentStatus.RESCHEDULED, AppointmentStatus.COMPLETED)))
            return new CheckoutStatus(slotId, Stage.BOOKING_CONFIRMED, 0);
        long deadline = started + java.time.Duration.ofMinutes(5).toMillis();
        var orders = payments.findByCheckoutSlotAndCheckoutOwnerAndOrderCreatedMsBetween(
                slotId, owner, started, deadline);
        // Ambiguous captures and provider reviews take precedence over expiry or a failed attempt.
        boolean failed = false;
        for (var order : orders) {
            if (order.getAppointmentBooking() != null) {
                failed = true;
                continue;
            }
            if (order.getReviewReason() != null)
                return new CheckoutStatus(slotId, Stage.PAYMENT_PENDING, 0);
            if (order.getRefundStatus() != com.harsh.AppointDoctor.Enums.RefundStatus.NOT_REQUIRED
                    || Long.valueOf(Long.MAX_VALUE).equals(order.getReconcileAfterMs())) {
                failed = true;
                continue;
            }
            return new CheckoutStatus(slotId, Stage.PAYMENT_PENDING, 0);
        }
        if (failed) return new CheckoutStatus(slotId, Stage.BOOKING_FAILED, 0);
        var slot = slotRepo.findById(slotId).orElse(null);
        if (deadline > now && slot != null && !slot.isUnavailable() && slot.getStatus() == SlotStatus.AVAILABLE
                && slot.getDoctor().getAccountStatus() == com.harsh.AppointDoctor.Enums.AccountStatus.COMPLETE) {
            long untilVisit = slot.getSlotDate().atTime(slot.getSlotTime()).atZone(clock.getZone())
                    .toInstant().toEpochMilli() - now;
            long ttl = Math.min(Math.min(deadline - now, untilVisit), lockService.remainingMillis(slot, owner));
            if (ttl > 0) return new CheckoutStatus(slotId, Stage.AWAITING_CHECKOUT, ttl);
        }
        return new CheckoutStatus(slotId, Stage.SESSION_EXPIRED, 0);
    }

    public record Receipt(java.util.UUID appointmentId, String doctorName, LocalDate date, LocalTime time,
                          String zone, AppointmentStatus status, String paymentMethod, String doctorId,
                          boolean canCancel, boolean upcoming) {}

    @Transactional(readOnly = true)
    public Optional<Receipt> receipt(java.util.UUID id, String email) {
        return appointmentRepo.findByAppointmentIdAndEmail(id, email).map(booking -> {
            var slot = booking.getSlot();
            var doctor = slot.getDoctor();
            var name = java.util.stream.Stream.of(doctor.getFirstName(), doctor.getLastName())
                    .filter(java.util.Objects::nonNull).collect(java.util.stream.Collectors.joining(" "));
            return new Receipt(id, name, slot.getSlotDate(), slot.getSlotTime(), clock.getZone().getId(),
                    booking.getStatus(), booking.getSelectedPayment(), doctor.getDoctorId(),
                    CancellationPolicy.eligible(booking, clock),
                    (booking.getStatus() == AppointmentStatus.BOOKED || booking.getStatus() == AppointmentStatus.RESCHEDULED)
                            && slot.getSlotDate().atTime(slot.getSlotTime()).isAfter(java.time.LocalDateTime.now(clock)));
        });
    }

    @Transactional
    public AppointmentBooking confirmBooking(
            String slotId,
            AppointmentBooking form,
            Payment payment,
            String userEmail, String idempotencyKey
    ) {
        AppointmentSlot slot = slotRepo.lockById(slotId)
                .orElseThrow(() -> new IllegalArgumentException("Slot not found"));

        schedule.refresh(slot);
        String key = null;
        if (idempotencyKey != null) {
            if (idempotencyKey.isBlank() || idempotencyKey.length() > 128) throw new IllegalArgumentException();
            key = java.util.UUID.nameUUIDFromBytes((userEmail + "\n" + idempotencyKey)
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
            var previous = appointmentRepo.findByRequestKey(key);
            if (previous.isPresent()) {
                var saved = previous.get();
                if ((form.getPatientIdentityId()!=null&&!form.getPatientIdentityId().equals(saved.getPatientIdentityId()))
                        || !saved.getSlot().getSlotId().equals(slotId)
                        || !java.util.Objects.equals(saved.getFullName(), form.getFullName())
                        || !java.util.Objects.equals(saved.getPatientEmail(), form.getPatientEmail())
                        || !java.util.Objects.equals(saved.getSelectedPatient(), form.getSelectedPatient())
                        || !java.util.Objects.equals(saved.getPhone(), form.getPhone())
                        || !java.util.Objects.equals(saved.getPayment() == null ? null : saved.getPayment().getOrderId(),
                                payment == null ? null : payment.getOrderId())
                        || !java.util.Objects.equals(saved.getSelectedPayment(), form.getSelectedPayment())) {
                    throw new IllegalStateException("Request key reused");
                }
                return saved;
            }
        }
        if (slot.getDoctor().getAccountStatus() != com.harsh.AppointDoctor.Enums.AccountStatus.COMPLETE || slot.isUnavailable() || slot.getStatus() != SlotStatus.AVAILABLE ||
                !slot.getSlotDate().atTime(slot.getSlotTime()).isAfter(java.time.LocalDateTime.now(clock))) {
            throw new IllegalStateException("Slot unavailable");
        }
        AppointmentBooking booking = new AppointmentBooking();
        booking.setRequestKey(key);
        booking.setPatientIdentityId(identities.resolve(userEmail,form));
        booking.setFullName(form.getFullName());
        booking.setPatientEmail(form.getPatientEmail());
        booking.setPhone(form.getPhone());
        booking.setSelectedPatient(form.getSelectedPatient());
        booking.setSelectedPayment(form.getSelectedPayment());
        if ("ONLINE".equalsIgnoreCase(form.getSelectedPayment())) {
            if (payment == null || payment.getOrderId() == null) throw new IllegalArgumentException();
            payment = payments.lockById(payment.getOrderId()).orElseThrow(IllegalArgumentException::new);
            if (!userEmail.equals(payment.getCheckoutOwner()) || !slotId.equals(payment.getCheckoutSlot())
                    || !slot.getDoctor().getDoctorId().equals(payment.getDoctorId())
                    || payment.getPaymentId() == null || payment.getReviewReason()!=null || payment.getAppointmentBooking() != null
                    || payment.getRefundStatus() != com.harsh.AppointDoctor.Enums.RefundStatus.NOT_REQUIRED) {
                throw new IllegalStateException("Verified payment required");
            }
        } else if ("CASH".equalsIgnoreCase(form.getSelectedPayment())) {
            payment = null;
        } else {
            throw new IllegalArgumentException("Invalid payment method");
        }

        boolean locked = lockService.isLockedByUser(
                slot.getDoctor().getDoctorId(),
                slot.getSlotDate(),
                slot.getSlotTime(),
                userEmail
        );

        if (!locked) {
            throw new IllegalStateException("Slot lock expired");
        }

        return saveReserved(slot, booking, payment, userEmail);
    }

    // Called from the follow-up transaction after locking the recommendation and validating the slot.
    AppointmentBooking bookReturn(AppointmentBooking source, AppointmentSlot slot, FollowUp plan) {
        String doctor = slot.getDoctor().getDoctorId();
        String hold = "follow-up:" + java.util.UUID.randomUUID();
        if (!lockService.lockSlot(doctor, slot.getSlotDate(), slot.getSlotTime(), hold)) {
            throw new IllegalStateException("Slot already reserved");
        }
        lockService.releaseTemporaryHold(slot, hold);
        var booking = new AppointmentBooking();
        booking.setPatientIdentityId(source.getPatientIdentityId());
        booking.setFullName(source.getFullName());
        booking.setPatientEmail(source.getPatientEmail());
        booking.setPhone(source.getPhone());
        booking.setSelectedPatient(source.getSelectedPatient());
        booking.setSelectedPayment(plan.fee == 0 ? "FREE" : "CASH");
        booking.setFollowUpFee(plan.fee);
        booking.setFollowUpFrom(plan.dueDate);
        booking.setFollowUpUntil(plan.validUntil);
        booking.setFollowUpReminder(slot.getSlotDate().minusDays(1));
        return saveReserved(slot, booking, null, source.getEmail());
    }

    AppointmentBooking bookWalkIn(AppointmentSlot slot, WalkIn.Intake intake, String key) {
        String owner=WalkIn.newOwner();
        var form=new AppointmentBooking();
        form.setFullName(intake.name().strip());
        form.setPhone(intake.phone());
        form.setSelectedPatient("WALK_IN");
        form.setSelectedPayment("CASH");
        form.setRequestKey(key);
        form.setPatientIdentityId(identities.resolve(owner,form));
        return saveReserved(slot,form,null,owner);
    }

    private AppointmentBooking saveReserved(AppointmentSlot slot, AppointmentBooking booking,
                                            Payment payment, String userEmail) {
        slot.setStatus(SlotStatus.BOOKED);
        schedule.capacity(slot);

        if (booking.getFollowUpFee() == null && payment == null) {
            booking.setAgreedFee(slot.getDoctor().getProfessional().getConsultationFees());
        }
        booking.setSlot(slot);
        booking.setStatus(AppointmentStatus.BOOKED);
        booking.setEmail(userEmail);

        if (payment != null) {
            payment.setAppointmentBooking(booking);
            booking.setPayment(payment);
        }

        AppointmentBooking savedBooking = appointmentRepo.save(booking);

        eventPublisher.publishEvent(
                new AppointmentBookingEvent(
                        savedBooking.getEmail(),
                        savedBooking.getSlot().getDoctor().getEmail(),
                        savedBooking.getAppointmentId(),
                        savedBooking.getFullName(),
                        savedBooking.getSlot().getDoctor().getFirstName() + " " + savedBooking.getSlot().getDoctor().getLastName(),
                        savedBooking.getSlot().getSlotDate(),
                        savedBooking.getSlot().getSlotTime(),
                        savedBooking.getSlot().getDoctor().getProfessional().getSpecialization()

                )
        );

        if (booking.getFollowUpFee() == null && !WalkIn.unlinked(userEmail)) lockService.releaseLock(slot, userEmail);

        return savedBooking;
    }

    @Transactional(readOnly = true)
    public boolean mayCancel(String email, java.util.UUID id) {
        var booking = appointmentRepo.findById(id).orElseThrow(IllegalArgumentException::new);
        if (!email.equals(booking.getEmail())) {
            throw new org.springframework.security.access.AccessDeniedException("Access denied");
        }
        return CancellationPolicy.eligible(booking, clock);
    }

    @Transactional(readOnly = true)
    public List<LocalTime> getBookedSlots(
            String doctorId,
            LocalDate appointmentDate) {

        List<AppointmentStatus> statuses = List.of(
                AppointmentStatus.BOOKED,
                AppointmentStatus.RESCHEDULED,
                AppointmentStatus.COMPLETED
        );

        return appointmentRepo.findBookedTimes(
                doctorId,
                appointmentDate,
                statuses
        );
    }

    @Transactional(readOnly = true)
    public Page<UserAppointmentResponse> list(String email, AppointmentFilter filter, Pageable page) {
        var now = java.time.LocalDateTime.now(clock);
        List<AppointmentStatus> statuses = switch (filter) {
            case ALL -> List.of(AppointmentStatus.values());
            case ACTIVE, NO_SHOW -> List.of(AppointmentStatus.BOOKED, AppointmentStatus.RESCHEDULED);
            case PAST -> List.of(AppointmentStatus.COMPLETED, AppointmentStatus.CANCELLED);
            default -> List.of(AppointmentStatus.valueOf(filter.name()));
        };
        boolean active = filter == AppointmentFilter.ACTIVE;
        var direction = active ? Sort.Direction.ASC : Sort.Direction.DESC;
        var sort = Sort.by(direction, "slot.slotDate", "slot.slotTime", "appointmentId");
        Pageable ordered = page.isPaged()
                ? PageRequest.of(page.getPageNumber(), page.getPageSize(), sort)
                : Pageable.unpaged(sort);
        return appointmentRepo.listForPatient(email, statuses, active, filter == AppointmentFilter.PAST, filter == AppointmentFilter.NO_SHOW,
                now.toLocalDate(), now.toLocalTime(), ordered);
    }
}
