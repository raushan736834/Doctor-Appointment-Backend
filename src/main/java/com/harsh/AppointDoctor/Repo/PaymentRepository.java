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

    List<Payment> findByRefundStatus(RefundStatus status);
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select p from Payment p where p.receiptId = :id")
    java.util.Optional<Payment> lockById(String id);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    Payment findByPaymentId(String paymentId);

}
