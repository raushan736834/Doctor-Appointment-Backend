package com.harsh.AppointDoctor.Services;

import com.harsh.AppointDoctor.DTOs.DoctorDTOs.DoctorAppointmentResponseDTO;
import com.harsh.AppointDoctor.Enums.AppointmentStatus;
import com.harsh.AppointDoctor.Models.AppointmentBooking;
import com.harsh.AppointDoctor.Models.UserPrincipal;
import com.harsh.AppointDoctor.Repo.AppointmentBookingRepo;
import com.harsh.AppointDoctor.Repo.DoctorOnboardingRepo.DoctorRepo;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;


@Service
@RequiredArgsConstructor
public class DoctorAppointmentService {

    private final AppointmentBookingRepo appointmentRepo;
    private final NotificationService notifications;
    private final DoctorRepo doctorRepo;
    private final java.time.Clock clock;

    public long doctorAllAppointment(String doctorId) {
        return appointmentRepo.countBySlot_Doctor_DoctorId(doctorId);
    }

    public Page<DoctorAppointmentResponseDTO> getDoctorAppointments(
            String doctorId,
            int page,
            int size,
            List<AppointmentStatus> statuses,
            LocalDate startDate,
            LocalDate endDate, boolean walkInsOnly
    ) {
        Pageable pageable = PageRequest.of(
                page,
                size,
                Sort.by(
                        Sort.Order.asc("slot.slotDate"),
                        Sort.Order.asc("slot.slotTime")
                )
        );

        return appointmentRepo.findDoctorAppointmentsBetweenDates(
                doctorId,
                startDate,
                endDate,
                statuses, walkInsOnly,
                pageable
        ).map(row -> {
            if(row.isProposalEligible())row.setRescheduleUntil(DoctorRescheduling.deadline(
                row.getAppointmentDate(),row.getAppointmentTime(),clock));
            return row;
        });
    }

    public String extractDoctorId(Authentication authentication) {
        UserPrincipal principal = (UserPrincipal) authentication.getPrincipal();

        if (!principal.isDoctor()) {
            throw new AccessDeniedException("User is not a doctor");
        }

        var doctor = doctorRepo.findByEmail(principal.getUsername());
        if (doctor == null || doctor.getAccountStatus() != com.harsh.AppointDoctor.Enums.AccountStatus.COMPLETE) throw new AccessDeniedException("Approval required");
        return doctor.getDoctorId();
    }

    @Transactional
    public void markAppointmentAsComplete(UUID appointmentId, Authentication authentication) {
        AppointmentBooking appointment = appointmentRepo.lockById(appointmentId)
                .orElseThrow(() -> new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND));

        UserPrincipal principal = (UserPrincipal) authentication.getPrincipal();
        String doctorEmail = principal.getUsername();

        extractDoctorId(authentication);
        if (!doctorEmail.equals(appointment.getSlot().getDoctor().getEmail())){
            throw new AccessDeniedException("You are not authorized to complete this appointment");
        }

        if (appointment.getStatus() != AppointmentStatus.BOOKED && appointment.getStatus() != AppointmentStatus.RESCHEDULED) {
            throw new IllegalStateException("Appointment is not active");
        }

        var slot=appointment.getSlot();
        var now=clock.instant();
        if (slot.getSlotDate().atTime(slot.getSlotTime()).atZone(clock.getZone()).toInstant().isAfter(now))
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT,"Visit has not started");
        if (appointment.getPendingCancellationEvent()!=null || appointment.getConsultationStatus()!=com.harsh.AppointDoctor.Enums.ConsultationStatus.IN_CONSULTATION)
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT,"Start consultation first");
        appointment.setConsultationStatus(com.harsh.AppointDoctor.Enums.ConsultationStatus.COMPLETED);
        appointment.setPendingCancellationEvent(null);
        appointment.setCompletedAt(now.toEpochMilli());
        appointment.setCompletedBy(doctorEmail);
        appointment.setStatus(AppointmentStatus.COMPLETED);
        appointmentRepo.save(appointment);
        notifications.sendNotification(appointment.getEmail(),"Clinic queue","Your consultation is complete.",
                AppointmentStatus.COMPLETED,appointmentId.toString());
    }
}
