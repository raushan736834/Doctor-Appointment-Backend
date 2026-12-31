package com.harsh.AppointDoctor.Controllers;

import com.harsh.AppointDoctor.DTOs.ApiResponse;
import com.harsh.AppointDoctor.Services.PaymentService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.Map;
import java.security.Principal;

@RestController
@RequestMapping("/api/payment")
@lombok.RequiredArgsConstructor
public class PaymentController {
    private final PaymentService paymentService;

    public record CreateOrder(@NotBlank @Size(max=255) String slotId) {}
    public record Verify(@NotNull @Pattern(regexp="order_[A-Za-z0-9]{1,100}") String razorpay_order_id,
                         @NotNull @Pattern(regexp="pay_[A-Za-z0-9]{1,100}") String razorpay_payment_id,
                         @NotNull @Pattern(regexp="[a-fA-F0-9]{64}") String razorpay_signature) {}

    @PostMapping("/create-order")
    public ResponseEntity<?> createOrder(@Valid @RequestBody CreateOrder req, Principal actor) {
        var order = paymentService.createOrder(req.slotId(), actor.getName());
        Map<String, Object> result = Map.of("orderId", order.id(), "amount", order.amount(),
                "currency", "INR", "key", paymentService.getRazorpayKeyId());
        return ResponseEntity.ok(ApiResponse.success(result, "", 200));
    }

    @ExceptionHandler(PaymentService.CapturePending.class)
    public ResponseEntity<?> capturePending() {
        return ResponseEntity.accepted().body(ApiResponse.error("CAPTURE_PENDING", 202));
    }

    @PostMapping("/verify")
    public ResponseEntity<?> verify(@Valid @RequestBody Verify req, Principal actor) {
        if (!paymentService.verifyCheckout(actor.getName(), req.razorpay_order_id(),
                req.razorpay_payment_id(), req.razorpay_signature())) throw new IllegalArgumentException();
        return ResponseEntity.ok(ApiResponse.success(null, "success", 200));
    }
}
