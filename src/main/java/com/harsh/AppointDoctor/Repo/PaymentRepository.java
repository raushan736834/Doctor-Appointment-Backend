package com.harsh.AppointDoctor.Repo;

import com.harsh.AppointDoctor.Enums.RefundStatus;
import com.harsh.AppointDoctor.Models.Payment;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface PaymentRepository extends JpaRepository<Payment, String> {
    @org.springframework.data.jpa.repository.Query("""
        select p.receiptId from Payment p where p.appointmentBooking is null
        and p.paymentId is not null and p.refundStatus = :status
        and p.capturedAtMs <= :cutoff order by p.capturedAtMs, p.receiptId
        """)
    List<String> recoverable(RefundStatus status, long cutoff, org.springframework.data.domain.Pageable page);

    boolean existsByPaymentId(String paymentId);

    @org.springframework.data.jpa.repository.Query("""
        select p.receiptId from Payment p
        where p.reviewReason is null and (p.reconcileAfterMs is null or p.reconcileAfterMs <= :now)
        and p.refundStatus='NOT_REQUIRED' and p.paymentId is null and p.orderId is not null
        and p.appointmentBooking is null and p.checkoutOwner is not null
        order by coalesce(p.reconcileAfterMs,0),p.receiptId
        """)
    List<String> dueOrders(long now, org.springframework.data.domain.Pageable page);

    // Disjoint branches let MySQL start each lookup from its selective index.
    // Apply ordering and the batch limit once, across all three sources.
    @org.springframework.data.jpa.repository.Query(value = """
        SELECT candidates.receipt_id FROM (
            SELECT p.receipt_id, p.reconcile_after_ms FROM payment p
            WHERE p.refund_status IN ('QUEUED','FAILED','INITIATED')
              AND p.review_reason IS NULL AND (p.reconcile_after_ms IS NULL OR p.reconcile_after_ms <= :now)
            UNION ALL
            SELECT p.receipt_id, p.reconcile_after_ms FROM appointment_booking b
            JOIN payment p ON p.appointment_id=b.appointment_id
            WHERE b.status='CANCEL_PENDING' AND p.refund_status='NOT_REQUIRED'
              AND p.review_reason IS NULL AND (p.reconcile_after_ms IS NULL OR p.reconcile_after_ms <= :now)
            UNION ALL
            SELECT p.receipt_id, p.reconcile_after_ms FROM payment p
            WHERE p.appointment_id IS NULL AND p.refund_status='NOT_REQUIRED'
              AND p.checkout_owner IS NOT NULL AND p.payment_id IS NOT NULL
              AND (p.captured_at_ms IS NULL OR p.captured_at_ms <= :cutoff)
              AND p.review_reason IS NULL AND (p.reconcile_after_ms IS NULL OR p.reconcile_after_ms <= :now)
        ) candidates ORDER BY coalesce(candidates.reconcile_after_ms,0), candidates.receipt_id LIMIT :batchSize
        """, nativeQuery = true)
    List<String> dueRefunds(long now, long cutoff, int batchSize);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select p from Payment p where p.receiptId = :id")
    java.util.Optional<Payment> lockById(String id);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    Payment findByPaymentId(String paymentId);

    List<Payment> findByCheckoutSlotAndCheckoutOwnerAndOrderCreatedMsBetween(
            String slotId, String owner, long start, long end);
}
