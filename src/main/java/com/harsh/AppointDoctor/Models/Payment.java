package com.harsh.AppointDoctor.Models;

import com.fasterxml.jackson.annotation.JsonBackReference;
import com.harsh.AppointDoctor.Enums.RefundStatus;
import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

@Entity
@Data
@Table(name="payment")
public class Payment {
    @Id
    private String receiptId;
    @Column(unique = true)
    private String paymentId;
    @com.fasterxml.jackson.annotation.JsonIgnore
    private String checkoutOwner;
    private String checkoutSlot;
    private Integer amountPaise;
    private Long capturedAtMs;
    private String orderId;
    private String doctorId;

    @Enumerated(EnumType.STRING)
    private RefundStatus refundStatus = RefundStatus.NOT_REQUIRED;
    private String refundId;

    private int refundRetryCount = 0;
    private LocalDateTime lastRetryAt;

    @OneToOne
    @JsonBackReference
    @JoinColumn(name = "appointment_id")
    private AppointmentBooking appointmentBooking;

    public boolean canRequestFullRefund() {
        return appointmentBooking!=null && refundStatus==RefundStatus.NOT_REQUIRED && refundId==null
                && paymentId!=null && paymentId.matches("pay_[a-zA-Z0-9]+")
                && capturedAtMs!=null && capturedAtMs>0 && amountPaise!=null && amountPaise>0;
    }
}
