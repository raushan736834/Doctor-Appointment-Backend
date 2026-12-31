package com.harsh.AppointDoctor.Services;

import com.harsh.AppointDoctor.Enums.*;
import com.harsh.AppointDoctor.Models.Payment;
import com.harsh.AppointDoctor.Repo.PaymentRepository;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.json.JSONObject;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.transaction.support.TransactionTemplate;

import static com.harsh.AppointDoctor.Enums.RefundStatus.*;

@Service
@Slf4j
@RequiredArgsConstructor
public class PaymentReconciler {
    private final PaymentRepository repo;
    private final PaymentReconciliationService captures;
    private final RefundReconciliationService refunds;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final CommonAppointmentService cancellations;

    @Value("${refund.retry.max:5}") private int maxRetries;
    @Value("${refund.retry.interval.minutes:10}") private int retryMinutes;
    @Value("${payment.recovery.minutes:15}") private int graceMinutes;
    @Value("${payment.capture.window-hours:24}") private int captureHours;
    @Value("${refund.review.hours:24}") private int reviewHours;
    private static final long LEASE = 120_000L;

    public long cutoff() {
        return clock.millis() - Duration.ofMinutes(Math.max(1,graceMinutes)).toMillis();
    }

    record Claim(String receipt, String token, String payment, String order, String refund,
                         Integer amount, String key, UUID appointment, boolean readOnly, boolean overdue) {}
    record Result(JSONObject capture, String refund, RefundStatus status, String review) {
        static Result review(String reason) { return new Result(null,null,null,reason); }
    }

    // Explicitly suspend caller transactions. Only claim and apply hold a database lock.
    @Transactional(propagation=Propagation.NOT_SUPPORTED)
    public boolean reconcile(String receipt, boolean manual) {
        Claim claim = tx.execute(status -> claim(receipt,manual));
        if (claim==null) return false;
        Result result;
        try {
            result = claim.payment()==null ? captures.inspect(claim)
                    : refunds.inspect(claim, () -> reserveAttempt(claim));
        } catch (RuntimeException failure) {
            log.warn("Razorpay check inconclusive for receipt {} ({})",receipt,failure.getClass().getSimpleName());
            result = new Result(null,null,FAILED,null);
        }
        Result observed = result;
        tx.executeWithoutResult(status -> apply(claim,observed));
        if (claim.appointment()!=null) cancellations.finishRefundedCancellation(claim.appointment());
        return true;
    }

    private Claim claim(String receipt, boolean manual) {
        var p = repo.lockById(receipt).orElse(null);
        long now = clock.millis();
        if (p==null || p.getRefundStatus()==COMPLETED || p.getRefundStatus()==null) return null;
        if (p.getReconcileAfterMs()!=null && p.getReconcileAfterMs()>now) return null;
        if (manual != (p.getReviewReason()!=null)) return null;
        var booking=p.getAppointmentBooking();
        UUID appointment=booking==null ? null : booking.getAppointmentId();
        String key=null;
        if (p.getPaymentId()==null) {
            if (booking!=null || p.getCheckoutOwner()==null || p.getRefundStatus()!=NOT_REQUIRED
                    || p.getOrderId()==null || !p.getOrderId().matches("order_[A-Za-z0-9]+")
                    || !p.getOrderId().equals(receipt)) {
                flag(p,"INVALID_ORDER_REFERENCE");
                return null;
            }
            if (p.getOrderCreatedMs()==null) p.setOrderCreatedMs(now);
        } else {
            if (booking==null) {
                if (p.getCheckoutOwner()==null || p.getCapturedAtMs()==null) {
                    flag(p,"MISSING_CHECKOUT");
                    return null;
                }
                if (p.getCapturedAtMs()>cutoff()) {
                    p.setReconcileAfterMs(p.getCapturedAtMs()+now-cutoff());
                    return null;
                }
                key=UUID.nameUUIDFromBytes(p.getPaymentId().getBytes(StandardCharsets.UTF_8)).toString();
            } else {
                var state=booking.getStatus();
                if (state!=AppointmentStatus.CANCEL_PENDING &&
                    !((state==AppointmentStatus.CANCELLED || state==AppointmentStatus.EXPIRED)
                        && p.getRefundStatus()!=NOT_REQUIRED)) {
                    if (p.getRefundStatus()!=NOT_REQUIRED) flag(p,"BOOKING_CONFLICT");
                    return null;
                }
                key=appointment.toString();
            }
            if (p.getRefundStatus()==NOT_REQUIRED) p.setRefundStatus(QUEUED);
            if (p.getRefundStartedMs()==null) p.setRefundStartedMs(now);
            if (!p.getPaymentId().matches("pay_[A-Za-z0-9]+") ||
                    (p.getRefundId()!=null && !p.getRefundId().matches("rfnd_[A-Za-z0-9]+"))) {
                flag(p,"INVALID_PROVIDER_REFERENCE");
                return null;
            }
        }
        if (p.getAmountPaise()==null || p.getAmountPaise()<=0) {
            flag(p,"MISSING_CAPTURE_AMOUNT");
            return null;
        }
        var token=UUID.randomUUID().toString();
        p.setReconcileToken(token);
        p.setReconcileAfterMs(now+LEASE);
        return new Claim(receipt,token,p.getPaymentId(),p.getOrderId(),p.getRefundId(),p.getAmountPaise(),
                key,appointment,manual || p.getRefundStatus()==INITIATED,
                p.getPaymentId()==null && now>=captureDeadline(p));
    }

    private boolean reserveAttempt(Claim c) {
        // Persist the attempt BEFORE calling Razorpay. Recheck ownership after both reads.
        Boolean send=tx.execute(status -> {
            Payment p=owned(c);
            if (p==null || p.getRefundId()!=null || p.getReconcileAfterMs()<=clock.millis()) return false;
            if (p.getRefundRetryCount()>=1+Math.max(0,maxRetries) || stale(p)) {
                flag(p,"RETRY_LIMIT");
                return false;
            }
            p.setRefundRetryCount(p.getRefundRetryCount()+1);
            p.setLastRetryAt(LocalDateTime.now(clock));
            return true;
        });
        return Boolean.TRUE.equals(send);
    }

    private Payment owned(Claim c) {
        var p=repo.lockById(c.receipt()).orElse(null);
        if (p==null || !c.token().equals(p.getReconcileToken()) || p.getRefundStatus()==COMPLETED
                || !Objects.equals(p.getOrderId(),c.order())
                || !Objects.equals(p.getPaymentId(),c.payment()) || !Objects.equals(p.getRefundId(),c.refund())
                || !Objects.equals(p.getAmountPaise(),c.amount())) return null;
        return p;
    }

    private long captureDeadline(Payment p) {
        return p.getOrderCreatedMs()+Duration.ofHours(Math.max(1,captureHours)).toMillis();
    }

    private boolean stale(Payment p) {
        return p.getRefundStartedMs()!=null && clock.millis()-p.getRefundStartedMs()>=
                Duration.ofHours(Math.max(1,reviewHours)).toMillis();
    }

    private void flag(Payment p,String code) {
        p.setReviewReason(code);
        p.setReconcileToken(null);
        p.setReconcileAfterMs(null);
        log.error("Payment requires review: receipt={} code={}",p.getReceiptId(),code);
    }

    private void apply(Claim c, Result result) {
        var p=owned(c);
        if (p==null) return; // A webhook or another lease already won.
        long now=clock.millis();
        p.setReconcileToken(null);
        long interval=Duration.ofMinutes(Math.max(1,retryMinutes)).toMillis();
        if (result.refund()!=null) {
            p.setRefundId(result.refund());
            p.setRefundStatus(result.status());
        }
        if (result.review()!=null) {
            flag(p,result.review());
        } else if (result.status()==COMPLETED) {
            if (p.getRefundCompletedMs() == null) p.setRefundCompletedMs(now);
            p.clearWork();
        } else if (result.status()==FAILED) {
            if (c.payment()!=null && c.refund()==null && p.getRefundStatus()!=INITIATED)
                p.setRefundStatus(FAILED);
            int failures=p.getReconcileFailures()+1;
            p.setReconcileFailures(failures);
            if (failures>maxRetries || stale(p) || p.getReviewReason()!=null) flag(p,"CHECKS_EXHAUSTED");
            else p.setReconcileAfterMs(now+interval*(1L<<Math.min(4,failures-1)));
        } else if (c.payment()==null) {
            if (result.capture()!=null) {
                if (repo.existsByPaymentId(result.capture().getString("id"))) flag(p,"DUPLICATE_CAPTURE");
                else PaymentService.applyCapture(p,result.capture(),now);
            } else if (p.getReviewReason()!=null) {
                // An empty lookup cannot clear a previously observed discrepancy.
                flag(p,p.getReviewReason());
            }
            else {
                p.clearWork();
                // Dormant unpaid orders can still receive signed capture webhooks.
                long deadline=captureDeadline(p);
                p.setReconcileAfterMs(now>=deadline ? Long.MAX_VALUE : now+interval);
            }
        } else if (stale(p)) {
            flag(p,"STALE_REFUND");
        } else {
            p.clearWork();
            p.setReconcileAfterMs(now+interval);
        }
    }
}
