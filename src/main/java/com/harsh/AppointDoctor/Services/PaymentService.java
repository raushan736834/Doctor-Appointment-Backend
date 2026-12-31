package com.harsh.AppointDoctor.Services;

import com.harsh.AppointDoctor.Enums.*;
import com.harsh.AppointDoctor.Models.Payment;
import com.harsh.AppointDoctor.Repo.*;
import com.harsh.AppointDoctor.Utility.SignatureVerifier;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Objects;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.json.JSONObject;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.transaction.support.TransactionTemplate;

@Service
@RequiredArgsConstructor
public class PaymentService {
    private final AppointmentSlotRepo slots;
    private final SlotLockService locks;
    private final PaymentRepository payments;
    private final RazorpayGateway gateway;
    private final Clock clock;
    private final TransactionTemplate tx;
    @Getter @Value("${razorpay.key.id}") private String razorpayKeyId;
    @Value("${razorpay.key.secret}") private String secret;

    public record Order(String id, int amount) {}
    private record Quote(String doctor, int amount) {}

    private Quote quote(String id, String owner) {
        var slot = slots.findById(id).orElseThrow(IllegalArgumentException::new);
        var doctor = slot.getDoctor();
        if (doctor.getAccountStatus()!=AccountStatus.COMPLETE || slot.isUnavailable() || slot.getStatus()!=SlotStatus.AVAILABLE
                || !slot.getSlotDate().atTime(slot.getSlotTime()).isAfter(LocalDateTime.now(clock))
                || !locks.isLockedByUser(doctor.getDoctorId(),slot.getSlotDate(),slot.getSlotTime(),owner))
            throw new IllegalStateException("Reserve slot first");
        int amount = Math.multiplyExact(doctor.getProfessional().getConsultationFees(),100);
        if (amount <= 0) throw new IllegalArgumentException("Invalid consultation fee");
        return new Quote(doctor.getDoctorId(),amount);
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public Order createOrder(String slotId, String owner) {
        Quote price = Objects.requireNonNull(tx.execute(status -> quote(slotId,owner)));
        JSONObject order = gateway.createOrder(price.amount());
        String id = order.optString("id");
        if (!id.matches("order_[a-zA-Z0-9]+") || !matchesAmount(order,price.amount())
                || !"INR".equals(order.optString("currency")))
            throw new org.springframework.web.client.RestClientException("Order mismatch");
        tx.executeWithoutResult(status -> {
            if (!price.equals(quote(slotId,owner))) throw new IllegalStateException("Quote changed");
            if (payments.existsById(id)) throw new IllegalStateException("Duplicate order");
            var p = new Payment();
            p.setReceiptId(id);
            p.setOrderId(id);
            p.setCheckoutOwner(owner);
            p.setCheckoutSlot(slotId);
            p.setAmountPaise(price.amount());
            p.setDoctorId(price.doctor());
            p.setOrderCreatedMs(clock.millis());
            p.setReconcileAfterMs(clock.millis()+300000L);
            payments.save(p);
        });
        return new Order(id,price.amount());
    }

    public static final class CapturePending extends RuntimeException {}

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public boolean verifyCheckout(String owner,String orderId,String paymentId,String signature) {
        if (orderId==null || paymentId==null || signature==null || !paymentId.matches("pay_[A-Za-z0-9]+")
                || !SignatureVerifier.verify(orderId+"|"+paymentId,signature,secret)) return false;
        var before = payments.findById(orderId).orElseThrow(IllegalArgumentException::new);
        if (!eligible(before,owner)) return false;
        if (before.getPaymentId()!=null) return paymentId.equals(before.getPaymentId());
        JSONObject capture = gateway.payment(paymentId);
        if (!paymentId.equals(capture.optString("id"))) return false;
        // Checkout can return before automatic capture. Never authorize a booking on this state.
        if ("authorized".equals(capture.optString("status"))) {
            if (!orderId.equals(capture.optString("order_id")) || !"INR".equals(capture.optString("currency"))
                    || !matchesAmount(capture,before.getAmountPaise())
                    || (capture.has("amount_refunded") && capture.getBigDecimal("amount_refunded").signum()!=0))
                return false;
            throw new CapturePending();
        }
        return Boolean.TRUE.equals(tx.execute(status -> {
            var p = payments.lockById(orderId).orElseThrow();
            if (!eligible(p,owner)) return false;
            applyCapture(p,capture,clock.millis());
            return paymentId.equals(p.getPaymentId());
        }));
    }

    private boolean eligible(Payment p,String owner) {
        return owner.equals(p.getCheckoutOwner()) && p.getRefundStatus()==RefundStatus.NOT_REQUIRED
                && p.getReviewReason()==null;
    }

    @Transactional
    public void recordCapture(JSONObject capture) {
        var p = payments.lockById(capture.getString("order_id")).orElse(null);
        if (p!=null && (p.getReviewReason()==null || "STALE_AUTHORIZATION".equals(p.getReviewReason()))
                && p.getCheckoutOwner()!=null) applyCapture(p,capture,clock.millis());
    }

    public static boolean matchesAmount(JSONObject item,Integer amount) {
        return amount!=null && amount>0 && item.opt("amount") instanceof Number
                && item.getBigDecimal("amount").compareTo(java.math.BigDecimal.valueOf(amount))==0;
    }

    static void applyCapture(Payment p, JSONObject capture, long now) {
        String id = capture.getString("id");
        if (!id.matches("pay_[a-zA-Z0-9]+") || !"captured".equals(capture.optString("status"))
                || !"INR".equals(capture.optString("currency"))
                || !capture.getString("order_id").equals(p.getOrderId())
                || (capture.has("amount_refunded") && capture.getBigDecimal("amount_refunded").signum()!=0)
                || !matchesAmount(capture,p.getAmountPaise())
                || (p.getPaymentId()!=null && !id.equals(p.getPaymentId())))
            throw new IllegalArgumentException("Capture mismatch");
        if (p.getPaymentId()==null && p.getRefundStatus()==RefundStatus.NOT_REQUIRED) {
            p.setPaymentId(id);
            p.setCapturedAtMs(now);
            p.clearWork();
        }
    }
}
