package com.harsh.AppointDoctor.Controllers;

import com.harsh.AppointDoctor.DTOs.ApiResponse;
import com.harsh.AppointDoctor.Enums.*;
import com.harsh.AppointDoctor.Models.AdminEvent;
import com.harsh.AppointDoctor.Repo.*;
import com.harsh.AppointDoctor.Services.CommonAppointmentService.RefundRequested;
import jakarta.persistence.EntityManager;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.security.Principal;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequiredArgsConstructor
public class AdminRefundController {
    private final AppointmentBookingRepo bookings;
    private final EntityManager db;
    private final ApplicationEventPublisher events;

    // The displayed amount is a stale-screen check only. The worker reads the capture.
    public record Request(@NotBlank @Size(max=255) String receiptId,
                          @NotNull @Positive Integer expectedPaise,
                          @NotBlank @Size(max=300) String reason) {}

    @PostMapping("/admin/appointments/{id}/full-refund")
    @ResponseStatus(ACCEPTED)
    @Transactional
    public ApiResponse<?> refund(@PathVariable UUID id, @Valid @RequestBody Request request, Principal actor) {
        // Same first lock as completion, cancellation and rescheduling.
        var booking=bookings.lockById(id).orElseThrow(()->new ResponseStatusException(NOT_FOUND));
        var status=booking.getStatus();
        boolean active=status==AppointmentStatus.BOOKED || status==AppointmentStatus.RESCHEDULED;
        if ((!active && status!=AppointmentStatus.CANCELLED && status!=AppointmentStatus.EXPIRED)
                || !"ONLINE".equalsIgnoreCase(booking.getSelectedPayment()))
            throw new ResponseStatusException(CONFLICT);

        var payment=booking.getPayment();
        if (payment==null || !payment.canRequestFullRefund() || !request.receiptId().equals(payment.getReceiptId()))
            throw new ResponseStatusException(CONFLICT);
        // Reload the inverse one-to-one association under the payment lock.
        db.refresh(payment,jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
        if (!payment.canRequestFullRefund() || !request.expectedPaise().equals(payment.getAmountPaise())
                || !id.equals(payment.getAppointmentBooking().getAppointmentId()))
            throw new ResponseStatusException(CONFLICT);

        payment.setRefundStatus(RefundStatus.QUEUED);
        if(active) {
            booking.setStatus(AppointmentStatus.CANCEL_PENDING);
            booking.setCancelledBy("ADMIN");
            booking.setReason("Full refund requested by administrator");
        }
        db.persist(new AdminEvent(actor.getName(),"FULL_REFUND_REQUESTED",id.toString(),request.reason().strip()));
        db.flush();
        events.publishEvent(new RefundRequested(id));
        return ApiResponse.success(RefundStatus.QUEUED,"Full refund queued",202);
    }
}
