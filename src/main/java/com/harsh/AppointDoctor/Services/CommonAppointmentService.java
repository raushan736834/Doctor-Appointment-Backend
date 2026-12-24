package com.harsh.AppointDoctor.Services;

import com.harsh.AppointDoctor.DTOs.AppointmentDTO;
import com.harsh.AppointDoctor.DTOs.RescheduleAppointmentReqDTO;
import com.harsh.AppointDoctor.Enums.AppointmentStatus;
import com.harsh.AppointDoctor.Enums.SlotStatus;
import com.harsh.AppointDoctor.Models.AppointmentBooking;
import com.harsh.AppointDoctor.Models.AppointmentSlot;
import com.harsh.AppointDoctor.Models.Payment;
import com.harsh.AppointDoctor.Models.UserPrincipal;
import com.harsh.AppointDoctor.Repo.AppointmentBookingRepo;
import com.harsh.AppointDoctor.Repo.AppointmentSlotRepo;
import com.harsh.AppointDoctor.events.AppointmentCancelledEvent;
import com.harsh.AppointDoctor.events.AppointmentRescheduledEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalTime;


@Service
@RequiredArgsConstructor
public class CommonAppointmentService {

    private final AppointmentBookingRepo appointmentRepo;
    private final ApplicationEventPublisher eventPublisher;

    private final AppointmentSlotRepo slotRepo;
    private final ClinicSchedule schedule;
    private final SlotLockService lockService;

    private final java.time.Clock clock;

    private void checkAffected(AppointmentBooking visit,String expected){
        if(expected==null)return;
        var current=slotRepo.lockById(visit.getSlot().getSlotId()).orElseThrow();
        schedule.refresh(current);
        if(!expected.equals(current.getSlotId()) || !current.isClosedBySchedule() || visit.getPendingCancellationEvent()!=null)
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT,
                    "Schedule changed. Refresh affected appointments.");
    }

    private void requireUpcoming(AppointmentBooking booking) {
        var slot = booking.getSlot();
        if (booking.getConsultationStartedAt()!=null || (booking.getStatus() != AppointmentStatus.BOOKED && booking.getStatus() != AppointmentStatus.RESCHEDULED)
                || !slot.getSlotDate().atTime(slot.getSlotTime()).isAfter(java.time.LocalDateTime.now(clock))) {
            throw new IllegalStateException("Appointment is no longer active");
        }
    }

    @Transactional
    public AppointmentStatus cancelAppointment(AppointmentDTO dto, Authentication authentication) {

        AppointmentBooking appointment = appointmentRepo.lockById(dto.getAppointmentId())
                .orElseThrow(() -> new IllegalArgumentException("Appointment not found"));

        String cancelledBy = resolveCancellationRole(authentication, appointment);

        if (appointment.getStatus() == AppointmentStatus.CANCELLED ||
                appointment.getStatus() == AppointmentStatus.CANCEL_PENDING) {
            return appointment.getStatus();
        }

        checkAffected(appointment,dto.getAffectedSlotId());
        requireUpcoming(appointment);
        if ("PATIENT".equals(cancelledBy) && !CancellationPolicy.eligible(appointment, clock)) {
            throw new IllegalStateException("Cancellation requires at least 24 hours notice");
        }
        appointment.setPendingCancellationEvent(null);
        appointment.setCancelledBy(cancelledBy);
        appointment.setReason(dto.getReason());

        if ("ONLINE".equalsIgnoreCase(appointment.getSelectedPayment())) {
            Payment payment = appointment.getPayment();
            if (payment == null || payment.getPaymentId() == null) {
                throw new IllegalStateException("Missing payment");
            }
            if (payment.getRefundStatus() == com.harsh.AppointDoctor.Enums.RefundStatus.NOT_REQUIRED) {
                payment.setRefundStatus(com.harsh.AppointDoctor.Enums.RefundStatus.QUEUED);
            }
            appointment.setStatus(AppointmentStatus.CANCEL_PENDING);
            eventPublisher.publishEvent(new RefundRequested(appointment.getAppointmentId()));
        } else {
            performCancellation(appointment);
            publishCancelEvent(appointment);
        }
        return appointment.getStatus();
    }

    public record RefundRequested(java.util.UUID appointmentId) {}

    @Transactional
    public void finishRefundedCancellation(java.util.UUID id) {
        var appointment = appointmentRepo.lockById(id).orElseThrow();
        if (appointment.getStatus() != AppointmentStatus.CANCEL_PENDING) return;
        var status = appointment.getPayment().getRefundStatus();
        if (status == com.harsh.AppointDoctor.Enums.RefundStatus.INITIATED ||
                status == com.harsh.AppointDoctor.Enums.RefundStatus.COMPLETED) {
            performCancellation(appointment);
            publishCancelEvent(appointment);
        }
    }

    private String resolveCancellationRole(Authentication authentication, AppointmentBooking appointment) {
        if (authentication == null || !authentication.isAuthenticated()) {
            throw new AccessDeniedException("Authentication required");
        }
        if (authentication.getAuthorities().stream()
                .anyMatch(role -> "ROLE_ADMIN".equals(role.getAuthority()))) {
            throw new AccessDeniedException("Use the audited administrator endpoint");
        }
        if (authentication.getPrincipal() instanceof UserPrincipal actor) {
            String email = actor.getUsername();
            if (actor.isDoctor() && email.equals(appointment.getSlot().getDoctor().getEmail())) {
                return "DOCTOR";
            }
            if (actor.isUser() && email.equals(appointment.getEmail())) {
                return "PATIENT";
            }
        }
        throw new AccessDeniedException("Access denied");
    }

    void cancelCashByAdmin(AppointmentBooking booking, String reason) {
        requireUpcoming(booking);
        booking.setCancelledBy("ADMIN");
        booking.setReason(reason);
        performCancellation(booking);
        publishCancelEvent(booking);
    }

    private void performCancellation(AppointmentBooking appointment) {
        appointment.setStatus(AppointmentStatus.CANCELLED);
        var released=slotRepo.lockById(appointment.getSlot().getSlotId()).orElseThrow();
        schedule.refresh(released);
        released.setStatus(SlotStatus.AVAILABLE);
        schedule.capacity(released);
        appointmentRepo.save(appointment);
    }

    private void publishCancelEvent(AppointmentBooking appointment) {

        eventPublisher.publishEvent(
                new AppointmentCancelledEvent(
                        appointment.getAppointmentId(),
                        appointment.getCancelledBy(),
                        appointment.getReason(),
                        appointment.getEmail(),
                        appointment.getSlot().getDoctor().getEmail(),
                        appointment.getFullName(),
                        appointment.getSlot().getDoctor().getFirstName() + " " +
                                appointment.getSlot().getDoctor().getLastName(),
                        appointment.getSlot().getSlotDate()
                )
        );
    }

    @Transactional
    public void rescheduleAppointment(
            RescheduleAppointmentReqDTO req,
            Authentication authentication
    ) {

        UserPrincipal principal = (UserPrincipal) authentication.getPrincipal();
        String userEmail = principal.getUsername();

        AppointmentBooking booking = appointmentRepo.lockById(req.getAppointmentId())
                .orElseThrow(() -> new IllegalArgumentException("Appointment not found"));

        if (principal.isDoctor()) {
            // Doctor can reschedule ONLY their own appointments
            if (!booking.getSlot().getDoctor().getEmail().equals(userEmail)) {
                throw new AccessDeniedException("You cannot reschedule this appointment");
            }
        } else if (principal.isUser()) {
            // Patient can reschedule ONLY their own appointment
            if (!booking.getEmail().equals(userEmail)) {
                throw new AccessDeniedException("You cannot reschedule this appointment");
            }
        } else {
            throw new AccessDeniedException("Unauthorized role");
        }

        checkAffected(booking,req.getAffectedSlotId());
        move(booking,req.getNewSlotId(),userEmail,principal.isDoctor() ? "DOCTOR" : "PATIENT");
    }

    void move(AppointmentBooking booking, String target, String userEmail, String actor) {
        move(booking,target,userEmail,actor,"ADMIN".equals(actor));
    }

    void calendarMove(AppointmentBooking booking,String target){
        move(booking,target,"calendar:"+java.util.UUID.randomUUID(),"DOCTOR",true);
    }

    private void move(AppointmentBooking booking,String target,String userEmail,String actor,boolean temporary){
        requireUpcoming(booking);
        AppointmentSlot oldSlot = booking.getSlot();

        AppointmentSlot newSlot = slotRepo.lockById(target)
                .orElseThrow(() -> new IllegalArgumentException("New Slot not found"));

        if (oldSlot.getSlotId().equals(newSlot.getSlotId())) {
            return;
        }

        schedule.refresh(newSlot);
        // Prevent double booking
        if (!oldSlot.getDoctor().getDoctorId().equals(newSlot.getDoctor().getDoctorId())
                || !newSlot.getSlotDate().atTime(newSlot.getSlotTime()).isAfter(java.time.LocalDateTime.now(clock))
                || newSlot.isUnavailable() || newSlot.getStatus() != SlotStatus.AVAILABLE) {
            throw new IllegalStateException("Selected slot already booked");
        }

        //  Redis lock verification
        boolean locked = temporary
                ? lockService.lockSlot(newSlot.getDoctor().getDoctorId(),newSlot.getSlotDate(),newSlot.getSlotTime(),userEmail)
                : lockService.isLockedByUser(
                newSlot.getDoctor().getDoctorId(),
                newSlot.getSlotDate(),
                newSlot.getSlotTime(),
                userEmail
        );

        if (!locked) {
            throw new IllegalStateException("Slot lock expired or owned by another user");
        }

        if(temporary)lockService.releaseTemporaryHold(newSlot,userEmail);
        LocalDate oldDate = oldSlot.getSlotDate();
        LocalTime oldTime = oldSlot.getSlotTime();

        // Release old slot
        schedule.refresh(oldSlot);
        oldSlot.setStatus(SlotStatus.AVAILABLE);

        // Book new slot
        newSlot.setStatus(SlotStatus.BOOKED);
        schedule.capacity(oldSlot);
        if(!oldDate.equals(newSlot.getSlotDate()))schedule.capacity(newSlot);

        booking.setPendingCancellationEvent(null);
        booking.setCheckedInAt(null);
        booking.setQueueToken(null);
        booking.setConsultationStatus(com.harsh.AppointDoctor.Enums.ConsultationStatus.SCHEDULED);
        booking.setSlot(newSlot);
        booking.setStatus(AppointmentStatus.RESCHEDULED);

        appointmentRepo.save(booking);

        // Release Redis lock
        if (!temporary) lockService.releaseLock(newSlot, userEmail);

        // Publish domain event (AFTER COMMIT)
        eventPublisher.publishEvent(
                new AppointmentRescheduledEvent(
                        booking.getEmail(),
                        newSlot.getDoctor().getEmail(),
                        booking.getAppointmentId(),
                        booking.getFullName(),
                        newSlot.getDoctor().getFirstName() + " " + newSlot.getDoctor().getLastName(),
                        oldDate,
                        newSlot.getSlotDate(),
                        oldTime,
                        newSlot.getSlotTime(),
                        actor
                )
        );
    }
}
