package com.harsh.AppointDoctor.Services;

import com.harsh.AppointDoctor.Enums.RefundStatus;
import com.harsh.AppointDoctor.Models.Payment;
import com.harsh.AppointDoctor.Repo.PaymentRepository;
import com.harsh.AppointDoctor.Utility.SignatureVerifier;
import com.razorpay.Order;
import com.razorpay.RazorpayClient;
import com.razorpay.RazorpayException;
import lombok.Getter;
import org.json.JSONObject;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.util.Base64;

@Service
public class PaymentService {

    private final com.harsh.AppointDoctor.Repo.AppointmentSlotRepo slots;
    private final SlotLockService locks;
    private final PaymentRepository paymentRepo;
    private final RazorpayClient razorpayClient;

    @Getter
    @Value("${razorpay.key.id}")
    private String razorpayKeyId;

    @Value("${razorpay.key.secret}")
    private String razorpaySecret;

    public PaymentService(PaymentRepository paymentRepo, RazorpayClient razorpayClient,
                          com.harsh.AppointDoctor.Repo.AppointmentSlotRepo slots, SlotLockService locks) {
        this.slots = slots;
        this.locks = locks;
        this.paymentRepo = paymentRepo;
        this.razorpayClient = razorpayClient;
    }

    @org.springframework.transaction.annotation.Transactional
    public Order createOrder(String slotId, String owner) throws RazorpayException {
        if (slotId == null) throw new IllegalArgumentException("Missing slot");
        var slot = slots.findById(slotId).orElseThrow(IllegalArgumentException::new);
        var doctor = slot.getDoctor();
        if (doctor.getAccountStatus() != com.harsh.AppointDoctor.Enums.AccountStatus.COMPLETE || slot.getStatus() != com.harsh.AppointDoctor.Enums.SlotStatus.AVAILABLE
                || !locks.isLockedByUser(doctor.getDoctorId(), slot.getSlotDate(), slot.getSlotTime(), owner)) {
            throw new IllegalStateException("Reserve slot first");
        }
        int amountInPaise = Math.multiplyExact(doctor.getProfessional().getConsultationFees(), 100);
        if (amountInPaise <= 0) throw new IllegalArgumentException("Invalid consultation fee");
        JSONObject opts = new JSONObject();
        opts.put("amount", amountInPaise);
        opts.put("currency", "INR");
        opts.put("receipt", "order_rcpt_" + System.currentTimeMillis());
        opts.put("payment_capture", 1);
        Order order = razorpayClient.orders.create(opts);
        Payment pending = new Payment();
        pending.setReceiptId(order.get("id"));
        pending.setOrderId(order.get("id"));
        pending.setCheckoutOwner(owner);
        pending.setCheckoutSlot(slotId);
        pending.setAmountPaise(amountInPaise);
        pending.setDoctorId(doctor.getDoctorId());
        paymentRepo.save(pending);
        return order;
    }

    @org.springframework.transaction.annotation.Transactional
    public boolean verifyCheckout(String owner, String orderId, String paymentId, String signature)
            throws RazorpayException {
        if (orderId == null || paymentId == null || signature == null
                || !verifySignature(orderId, paymentId, signature)) return false;
        Payment order = paymentRepo.lockById(orderId).orElseThrow(IllegalArgumentException::new);
        if (order.getRefundStatus() != RefundStatus.NOT_REQUIRED || !owner.equals(order.getCheckoutOwner())) return false;
        if (order.getPaymentId() != null) return paymentId.equals(order.getPaymentId());
        var captured = razorpayClient.payments.fetch(paymentId);
        if (!"captured".equals(captured.get("status")) || !"INR".equals(captured.get("currency"))
                || !orderId.equals(captured.get("order_id"))
                || !order.getAmountPaise().equals(captured.get("amount"))) return false;
        if (!paymentId.equals(captured.get("id"))) return false;
        order.setCapturedAtMs(System.currentTimeMillis());
        order.setPaymentId(paymentId);
        return true;
    }

    @org.springframework.transaction.annotation.Transactional
    public void recordCapture(JSONObject capture) {
        String orderId = capture.getString("order_id");
        Payment order = paymentRepo.lockById(orderId).orElse(null);
        if (order == null || order.getCheckoutOwner() == null) return;
        String id = capture.getString("id");
        if (!id.matches("pay_[a-zA-Z0-9]+") || !"captured".equals(capture.getString("status"))
                || !"INR".equals(capture.getString("currency"))
                || !orderId.equals(order.getOrderId())
                || !capture.getBigDecimal("amount").equals(java.math.BigDecimal.valueOf(order.getAmountPaise()))
                || (order.getPaymentId() != null && !id.equals(order.getPaymentId()))) {
            throw new IllegalArgumentException("Capture mismatch");
        }
        if (order.getPaymentId() == null && order.getRefundStatus() == RefundStatus.NOT_REQUIRED) {
            order.setPaymentId(id);
            order.setCapturedAtMs(System.currentTimeMillis());
        }
    }

    @Value("${payment.recovery.minutes:15}")
    private int graceMinutes = 15;

    public long recoveryCutoff() {
        return System.currentTimeMillis() - java.time.Duration.ofMinutes(Math.max(1, graceMinutes)).toMillis();
    }

    public boolean verifySignature(String orderId, String paymentId, String signature) {
        String payload = orderId + "|" + paymentId;
        return SignatureVerifier.verify(payload, signature, razorpaySecret);
    }

    @Value("${refund.retry.max}")
    private int maxRetries;

    @org.springframework.transaction.annotation.Transactional(propagation =
            org.springframework.transaction.annotation.Propagation.REQUIRES_NEW)
    public void submitRefund(String receiptId, boolean retry) {
        var payment = paymentRepo.lockById(receiptId).orElseThrow();
        if (payment.getPaymentId() == null || payment.getRefundId()!=null) return;
        boolean queued=payment.getRefundStatus()==RefundStatus.QUEUED;
        var booking = payment.getAppointmentBooking();
        String key;
        if (booking == null) {
            if (queued || payment.getCapturedAtMs() == null || payment.getCapturedAtMs() > recoveryCutoff()
                    || payment.getCheckoutOwner() == null) return;
            key = java.util.UUID.nameUUIDFromBytes(payment.getPaymentId()
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
        } else {
            var status = booking.getStatus();
            if (status != com.harsh.AppointDoctor.Enums.AppointmentStatus.CANCEL_PENDING &&
                    status != com.harsh.AppointDoctor.Enums.AppointmentStatus.CANCELLED &&
                    !(status==com.harsh.AppointDoctor.Enums.AppointmentStatus.EXPIRED && (queued || retry))) return;
            key = booking.getAppointmentId().toString();
        }
        if (retry) {
            if (payment.getRefundStatus() != RefundStatus.FAILED || payment.getRefundRetryCount() >= maxRetries) return;
            payment.setRefundRetryCount(payment.getRefundRetryCount() + 1);
            payment.setLastRetryAt(java.time.LocalDateTime.now());
        } else if (!queued && payment.getRefundStatus() != RefundStatus.NOT_REQUIRED) {
            return;
        }
        try {
            String auth = Base64.getEncoder()
                    .encodeToString((razorpayKeyId + ":" + razorpaySecret).getBytes());

            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            headers.set("Authorization", "Basic " + auth);

            // Keep the same key across retries after ambiguous transport failures.
            headers.set("X-Refund-Idempotency", key);
            // Ask for the exact full capture, even if another channel partially refunded it.
            JSONObject body=new JSONObject();
            if (payment.getAmountPaise()!=null && payment.getAmountPaise()>0) {
                body.put("amount",payment.getAmountPaise());
            } else if (queued) {
                throw new org.json.JSONException("Missing capture amount");
            }
            // Legacy automatic cancellations without a stored amount retain the original full-refund request.
            HttpEntity<String> entity = new HttpEntity<>(body.toString(), headers);

            JSONObject refund = requestRefund(payment.getPaymentId(), entity);
            if (!payment.getPaymentId().equals(refund.getString("payment_id"))
                    || (payment.getAmountPaise() != null && payment.getAmountPaise() != refund.getInt("amount"))) {
                throw new org.json.JSONException("Unexpected refund");
            }
            String providerStatus=refund.getString("status");
            String refundId=refund.getString("id");
            if (refundId.isBlank()) throw new org.json.JSONException("Missing refund ID");
            payment.setRefundId(refundId);
            payment.setRefundStatus(switch (providerStatus) {
                case "processed" -> RefundStatus.COMPLETED;
                case "failed" -> RefundStatus.FAILED;
                default -> RefundStatus.INITIATED;
            });
        } catch (org.springframework.web.client.RestClientException | org.json.JSONException failure) {
            payment.setRefundStatus(RefundStatus.FAILED);
            org.slf4j.LoggerFactory.getLogger(PaymentService.class).warn("Refund requires reconciliation");
        }
    }

    protected JSONObject requestRefund(String paymentId, HttpEntity<String> entity) {
        var factory = new org.springframework.http.client.SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(3000);
        factory.setReadTimeout(10000);
        RestTemplate restTemplate = new RestTemplate(factory);

        ResponseEntity<String> response = restTemplate.postForEntity(
                "https://api.razorpay.com/v1/payments/" + paymentId + "/refund",
                entity,
                String.class
        );

        return new JSONObject(response.getBody());
    }
}
