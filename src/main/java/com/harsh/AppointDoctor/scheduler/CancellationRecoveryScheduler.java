package com.harsh.AppointDoctor.scheduler;

import com.harsh.AppointDoctor.Enums.AppointmentStatus;
import com.harsh.AppointDoctor.Repo.AppointmentBookingRepo;
import com.harsh.AppointDoctor.Services.CommonAppointmentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;


@Service
@RequiredArgsConstructor
@Slf4j
public class CancellationRecoveryScheduler {

    private final AppointmentBookingRepo appointmentRepo;
    private final CommonAppointmentService appointmentService;

    private final com.harsh.AppointDoctor.Services.PaymentService payments;

    @org.springframework.transaction.event.TransactionalEventListener
    @org.springframework.scheduling.annotation.Async
    public void onCancellation(CommonAppointmentService.RefundRequested request) {
        recover(request.appointmentId());
    }

    @Scheduled(fixedDelayString = "${refund.recovery.ms:60000}")
    public void fixPendingCancellations() {
        for (var id : appointmentRepo.pendingRefundIds()) recover(id);
    }

    private void recover(java.util.UUID id) {
        try {
            var booking = appointmentRepo.findById(id).orElseThrow();
            if (booking.getPayment() == null) return;
            if (booking.getStatus()!=AppointmentStatus.CANCEL_PENDING &&
                    booking.getPayment().getRefundStatus()!=com.harsh.AppointDoctor.Enums.RefundStatus.QUEUED) return;
            payments.submitRefund(booking.getPayment().getReceiptId(), false);
            appointmentService.finishRefundedCancellation(id);
        } catch (RuntimeException failure) {
            log.error("Cancellation recovery failed for {}", id, failure);
        }
    }
}
