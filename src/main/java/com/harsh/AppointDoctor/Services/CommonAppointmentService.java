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
    private final RescheduleRequests requests;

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
        requests.supersede(appointment.getAppointmentId());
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
        requests.supersede(appointment.getAppointmentId());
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
    public String rescheduleAppointment(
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

        if(req.getAffectedSlotId()!=null){
            RescheduleError.checkSource(booking,clock);
            try {
                checkAffected(booking,req.getAffectedSlotId());
            } catch(org.springframework.web.server.ResponseStatusException changed) {
                throw RescheduleError.ORIGINAL_APPOINTMENT_CHANGED.conflict();
            }
        }
        if(principal.isDoctor()){
            requests.propose(booking,req.getNewSlotId(),userEmail,"DOCTOR");
            return "PENDING_PATIENT";
        }
        move(booking,req.getNewSlotId(),userEmail,"PATIENT",false);
        requests.supersede(booking.getAppointmentId());
        return "RESCHEDULED";
    }

    @Transactional
    public void reply(java.util.UUID bookingId,String requestId,String owner,boolean accept){
        var booking=appointmentRepo.lockById(bookingId).orElseThrow(()->new org.springframework.web.server.ResponseStatusException(
            org.springframework.http.HttpStatus.NOT_FOUND));
        var request=requests.decide(booking,requestId,owner,accept);
        if(accept){
            try{
                move(booking,request.getProposedSlot(),"approval:"+java.util.UUID.randomUUID(),"PATIENT",true);
            }catch(IllegalArgumentException|IllegalStateException ex){
                throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.CONFLICT,"The proposed slot is unavailable");
            }
        }
    }

    private void move(AppointmentBooking booking,String target,String userEmail,String actor,boolean temporary){
        RescheduleError.checkSource(booking,clock);
        AppointmentSlot oldSlot = booking.getSlot();

        AppointmentSlot newSlot = slotRepo.lockById(target)
                .orElseThrow(RescheduleError.TARGET_SLOT_UNAVAILABLE::conflict);

        if (oldSlot.getSlotId().equals(newSlot.getSlotId())) {
            return;
        }

        schedule.refresh(newSlot);
        if (booking.getFollowUpFrom() != null && (newSlot.getSlotDate().isBefore(booking.getFollowUpFrom())
                || newSlot.getSlotDate().isAfter(booking.getFollowUpUntil()))) {
            throw RescheduleError.FOLLOW_UP_WINDOW_VIOLATION.conflict();
        }
        RescheduleError.checkTarget(booking,newSlot,clock);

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
            throw (temporary ? RescheduleError.TARGET_SLOT_LOCKED : RescheduleError.TARGET_SLOT_HOLD_INVALID).conflict();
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
        if (booking.getFollowUpFrom() != null) booking.setFollowUpReminder(newSlot.getSlotDate().minusDays(1));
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
