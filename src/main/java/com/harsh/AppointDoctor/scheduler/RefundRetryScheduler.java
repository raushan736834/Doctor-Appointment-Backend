package com.harsh.AppointDoctor.scheduler;

import com.harsh.AppointDoctor.Enums.RefundStatus;
import com.harsh.AppointDoctor.Models.Payment;
import com.harsh.AppointDoctor.Repo.PaymentRepository;
import com.harsh.AppointDoctor.Services.PaymentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class RefundRetryScheduler {

    private final PaymentRepository paymentRepo;
    private final PaymentService paymentService;

    @Scheduled(fixedDelayString = "${payment.recovery.interval-ms:60000}")
    public void recoverCaptures() {
        for (String id : paymentRepo.recoverable(RefundStatus.NOT_REQUIRED, paymentService.recoveryCutoff(),
                org.springframework.data.domain.PageRequest.of(0, 50))) {
            try {
                paymentService.submitRefund(id, false);
            } catch (RuntimeException failure) {
                log.error("Capture recovery transaction failed", failure);
            }
        }
    }

    @Scheduled(fixedRateString = "${refund.retry.interval.minutes}", timeUnit = java.util.concurrent.TimeUnit.MINUTES)
    public void retryFailedRefunds() {
        for (Payment payment : paymentRepo.findByRefundStatus(RefundStatus.FAILED)) {
            try {
                paymentService.submitRefund(payment.getReceiptId(), true);
            } catch (RuntimeException failure) {
                log.error("Refund retry transaction failed", failure);
            }
        }
    }
}
