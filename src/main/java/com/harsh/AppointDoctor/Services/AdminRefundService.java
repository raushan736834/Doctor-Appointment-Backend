package com.harsh.AppointDoctor.Services;

import com.harsh.AppointDoctor.Enums.*;
import com.harsh.AppointDoctor.Models.AdminEvent;
import com.harsh.AppointDoctor.Repo.*;
import com.harsh.AppointDoctor.Services.CommonAppointmentService.RefundRequested;
import jakarta.persistence.EntityManager;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@org.springframework.stereotype.Service
@RequiredArgsConstructor
public class AdminRefundService {
    private final AppointmentBookingRepo bookings;
    private final EntityManager db;
    private final ApplicationEventPublisher events;

    @Transactional
    public void queue(UUID id, String receipt, int amount, String reason, String actor) {
        // Same first lock as completion, cancellation and rescheduling.
        var booking=bookings.lockById(id).orElseThrow(()->new ResponseStatusException(NOT_FOUND));
        var status=booking.getStatus();
        boolean active=status==AppointmentStatus.BOOKED || status==AppointmentStatus.RESCHEDULED;
        if ((active && booking.getConsultationStartedAt()!=null) || (!active && status!=AppointmentStatus.CANCELLED && status!=AppointmentStatus.EXPIRED)
                || !"ONLINE".equalsIgnoreCase(booking.getSelectedPayment()))
            throw new ResponseStatusException(CONFLICT);

        var payment=booking.getPayment();
        if (payment==null || !payment.canRequestFullRefund() || !receipt.equals(payment.getReceiptId()))
            throw new ResponseStatusException(CONFLICT);
        // Reload the inverse one-to-one association under the payment lock.
        db.refresh(payment,jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
        if (!payment.canRequestFullRefund() || amount != payment.getAmountPaise()
                || !id.equals(payment.getAppointmentBooking().getAppointmentId()))
            throw new ResponseStatusException(CONFLICT);

        payment.setRefundStatus(RefundStatus.QUEUED);
        if(active) {
            booking.setPendingCancellationEvent(null);
            booking.setStatus(AppointmentStatus.CANCEL_PENDING);
            booking.setCancelledBy("ADMIN");
            booking.setReason("Full refund requested by administrator");
        }
        db.persist(new AdminEvent(actor,"FULL_REFUND_REQUESTED",id.toString(),reason.strip()));
        db.flush();
        events.publishEvent(new RefundRequested(id));
    }
}
