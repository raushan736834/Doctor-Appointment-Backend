package com.harsh.AppointDoctor.Controllers;

import com.harsh.AppointDoctor.Enums.RefundStatus;
import com.harsh.AppointDoctor.Models.Payment;
import com.harsh.AppointDoctor.Services.PaymentService;
import com.harsh.AppointDoctor.Repo.PaymentRepository;
import com.razorpay.Utils;
import org.json.JSONObject;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/webhook/razorpay")
public class RazorpayWebhookController {

    @Value("${razorpay.webhook.secret}")
    private String webhookSecret;

    private final PaymentRepository paymentRepo;

    private final PaymentService payments;

    public RazorpayWebhookController(PaymentRepository paymentRepo,
                                     PaymentService payments) {
        this.paymentRepo = paymentRepo;
        this.payments = payments;
    }

    @org.springframework.transaction.annotation.Transactional
    @PostMapping
    public ResponseEntity<String> handleWebhook(
            @RequestHeader("X-Razorpay-Signature") String signature,
            @RequestBody String payload) {

        // ✅ STEP 1: VERIFY SIGNATURE
        if (!verifySignature(payload, signature)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body("Invalid signature");
        }

        JSONObject event = new JSONObject(payload);

        String type = event.getString("event");

        switch (type) {

            case "refund.processed":
                refund(event, RefundStatus.COMPLETED);
                break;

            case "refund.failed":
                refund(event, RefundStatus.FAILED);
                break;

            case "payment.captured":
                payments.recordCapture(event.getJSONObject("payload").getJSONObject("payment").getJSONObject("entity"));
                break;
        }

        return ResponseEntity.ok("Webhook handled");
    }

    // ✅ VERIFY WEBHOOK SIGNATURE
    private boolean verifySignature(String payload, String signature) {
        try {
            return Utils.verifyWebhookSignature(payload, signature, webhookSecret);
        } catch (Exception e) {
            return false;
        }
    }

    private void refund(JSONObject event, RefundStatus result) {
        JSONObject refund = event.getJSONObject("payload").getJSONObject("refund").getJSONObject("entity");
        String id = refund.getString("id");
        Payment payment = paymentRepo.findByPaymentId(refund.getString("payment_id"));
        if (payment == null || payment.getRefundStatus() == RefundStatus.COMPLETED) return;
        if (payment.getAmountPaise() != null && payment.getAmountPaise() != refund.getInt("amount")) return;
        // A timeout may leave us without the provider refund ID.
        if (payment.getRefundId() == null) {
            if (payment.getRefundStatus() != RefundStatus.FAILED &&
                    payment.getRefundStatus() != RefundStatus.QUEUED) return;
            payment.setRefundId(id);
        } else if (!id.equals(payment.getRefundId())) return;
        payment.setRefundStatus(result);
    }
}
