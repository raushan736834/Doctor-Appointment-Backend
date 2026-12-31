package com.harsh.AppointDoctor.Services;

import com.harsh.AppointDoctor.Enums.AppointmentStatus;
import com.harsh.AppointDoctor.Models.Notification;
import com.harsh.AppointDoctor.Repo.NotificationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.List;
import org.springframework.transaction.support.*;

@Service
@RequiredArgsConstructor
public class NotificationService {

    private final NotificationRepository notificationRepository;
    private final StompNotificationService stompNotificationService;

    private void store(Notification notification) {
        if (WalkIn.unlinked(notification.getUserEmail())) return;
        var saved=notificationRepository.save(notification);
        Runnable send=()->stompNotificationService.sendNotificationToUser(saved.getUserEmail(),saved);
        if(TransactionSynchronizationManager.isSynchronizationActive()
                && TransactionSynchronizationManager.isActualTransactionActive()){
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization(){
                @Override public void afterCommit(){send.run();}
            });
        } else send.run();
    }

    public void sendAppointmentCancelledNotification(String userEmail, String appointmentId,
            String doctorName, String appointmentDate) {
        String title = "Appointment Cancelled";
        String message = String.format("Your appointment with %s scheduled for %s has been cancelled.",
                doctorName, appointmentDate);

        Notification notification = new Notification(userEmail, title, message,
                AppointmentStatus.CANCELLED, appointmentId);

        store(notification);
    }

    public void sendAppointmentCancelledNotificationToDoctor(String doctorEmail, String appointmentId,
            String patientName, String appointmentDate) {
        String title = "Appointment Cancelled";
        String message = String.format("Appointment with patient %s scheduled for %s has been cancelled.",
                patientName, appointmentDate);

        Notification notification = new Notification(doctorEmail, title, message,
                AppointmentStatus.CANCELLED, appointmentId);

        store(notification);
    }

    public void sendAppointmentRescheduledNotification(String userEmail, String appointmentId,
                                                       String doctorName, LocalDate oldDate, LocalDate newDate) {
        String title = "Appointment Rescheduled";
        String message = String.format("Your appointment with Dr. %s has been rescheduled from %s to %s.",
                doctorName, oldDate, newDate);

        Notification notification = new Notification(userEmail, title, message,
                AppointmentStatus.RESCHEDULED, appointmentId);

        store(notification);
    }

    public void sendAppointmentRescheduledNotificationToDoctor(String doctorEmail, String appointmentId,
            String patientName, LocalDate oldDate, LocalDate newDate) {
        String title = "Appointment Rescheduled";
        String message = String.format("Appointment with patient %s has been rescheduled from %s to %s.",
                patientName, oldDate, newDate);

        Notification notification = new Notification(doctorEmail, title, message,
                AppointmentStatus.RESCHEDULED, appointmentId);

        store(notification);
    }

    // Combined method to send cancellation notifications to both parties
    public void sendAppointmentCancelledNotifications(String patientEmail, String doctorEmail,
            String appointmentId, String doctorName,
            String patientName, String appointmentDate) {
        // Send notification to patient
        sendAppointmentCancelledNotification(patientEmail, appointmentId, doctorName, appointmentDate);

        // Send notification to doctor
        sendAppointmentCancelledNotificationToDoctor(doctorEmail, appointmentId, patientName, appointmentDate);
    }

    // Combined method to send rescheduling notifications to both parties
    public void sendAppointmentRescheduledNotifications(String patientEmail, String doctorEmail,
            String appointmentId, String doctorName,
            String patientName, LocalDate oldDate, LocalDate newDate) {
        // Send notification to patient
        sendAppointmentRescheduledNotification(patientEmail, appointmentId, doctorName, oldDate, newDate);

        // Send notification to doctor
        sendAppointmentRescheduledNotificationToDoctor(doctorEmail, appointmentId, patientName, oldDate, newDate);
    }

    public record Inbox(List<Notification> items, String nextCursor) {}

    public Inbox inbox(String email, Long before, int size) {
        if(size<1 || size>100 || (before!=null && before<1))
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST);
        var limit=org.springframework.data.domain.PageRequest.of(0,size+1);
        var rows=before==null ? notificationRepository.findByUserEmailOrderByIdDesc(email,limit)
                : notificationRepository.findByUserEmailAndIdLessThanOrderByIdDesc(email,before,limit);
        if(rows.size()<=size)return new Inbox(rows,null);
        return new Inbox(rows.subList(0,size),rows.get(size-1).getId().toString());
    }

    public long getUnreadCount(String userEmail) {
        return notificationRepository.countUnreadByUserEmail(userEmail);
    }

    @Transactional
    public void markAsRead(Long notificationId) {
        notificationRepository.findById(notificationId).ifPresent(notification -> {
            com.harsh.AppointDoctor.Utility.CurrentPatient.requireOwner(notification.getUserEmail());
            notification.setRead(true);
            notificationRepository.save(notification);
        });
    }

    @Transactional
    public void markAllAsRead(String userEmail) {
        notificationRepository.markAllAsReadByUserEmail(userEmail);
    }

    public void sendNotification(String email, String title, String message, AppointmentStatus status, String appointmentId) {
        if (email != null) {
            Notification notification = new Notification(email, title, message, status, appointmentId);
            store(notification);
        }
    }

}