package com.harsh.AppointDoctor.scheduler;

import com.harsh.AppointDoctor.Repo.PaymentRepository;
import com.harsh.AppointDoctor.Services.PaymentReconciler;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentReconciliationScheduler {
    private final PaymentRepository payments;
    private final PaymentReconciler worker;
    private final java.time.Clock clock;

    @Scheduled(scheduler="paymentScheduler", fixedDelayString="${payment.recovery.interval-ms:60000}", initialDelayString="${payment.recovery.initial-ms:60000}")
    public void recover() {
        for (String receipt : payments.dueOrders(clock.millis(),PageRequest.of(0,50))) {
            try {
                worker.reconcile(receipt,false);
            } catch (RuntimeException e) {
                log.error("Payment recovery failed for {} ({})",receipt,e.getClass().getSimpleName());
            }
        }
    }
}
