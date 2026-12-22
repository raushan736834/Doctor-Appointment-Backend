package com.harsh.AppointDoctor.scheduler;

import com.harsh.AppointDoctor.Repo.AppointmentBookingRepo;
import com.harsh.AppointDoctor.Services.CommonAppointmentService;
import com.harsh.AppointDoctor.Services.PaymentReconciler;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
@Slf4j
public class CancellationRecoveryScheduler {
    private final AppointmentBookingRepo bookings;
    private final CommonAppointmentService cancellations;
    private final PaymentReconciler worker;

    @org.springframework.transaction.event.TransactionalEventListener
    @org.springframework.scheduling.annotation.Async
    public void onCancellation(CommonAppointmentService.RefundRequested request) {
        bookings.findById(request.appointmentId()).map(b->b.getPayment())
                .ifPresent(p->worker.reconcile(p.getReceiptId(),false));
    }

    // Recover a crash between provider acceptance and the separate slot-release transaction.
    @Scheduled(fixedDelayString="${refund.recovery.ms:60000}")
    public void fixPendingCancellations() {
        for (var id : bookings.readyCancellations(org.springframework.data.domain.PageRequest.of(0,50))) {
            try {
                cancellations.finishRefundedCancellation(id);
            } catch (RuntimeException failure) {
                log.error("Cancellation recovery failed for {}",id);
            }
        }
    }
}
