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

    @org.springframework.data.jpa.repository.Query("""
        select p.receiptId from Payment p left join p.appointmentBooking b
        where p.reviewReason is null and (p.reconcileAfterMs is null or p.reconcileAfterMs <= :now)
        and (p.refundStatus in ('QUEUED','FAILED','INITIATED') or
             (p.refundStatus='NOT_REQUIRED' and (b.status='CANCEL_PENDING' or
               (p.appointmentBooking is null and p.checkoutOwner is not null and p.paymentId is not null
                and (p.capturedAtMs is null or p.capturedAtMs <= :cutoff)))))
        order by coalesce(p.reconcileAfterMs,0),p.receiptId
        """)
    List<String> dueRefunds(long now, long cutoff, org.springframework.data.domain.Pageable page);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select p from Payment p where p.receiptId = :id")
    java.util.Optional<Payment> lockById(String id);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    Payment findByPaymentId(String paymentId);

}
