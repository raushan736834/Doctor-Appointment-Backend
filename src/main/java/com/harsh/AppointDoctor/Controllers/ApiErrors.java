package com.harsh.AppointDoctor.Controllers;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.access.AccessDeniedException;
import java.util.Map;

@RestControllerAdvice
public class ApiErrors {
    private ResponseEntity<?> failure(int status, String code, String message) {
        return ResponseEntity.status(status).body(Map.of("success", false, "message", message,
                "errorCode", code, "status", status));
    }

    @ExceptionHandler(com.harsh.AppointDoctor.Services.RescheduleError.Conflict.class)
    ResponseEntity<?> reschedule(com.harsh.AppointDoctor.Services.RescheduleError.Conflict error) {
        return failure(409,error.code.name(),error.getMessage());
    }

    @ExceptionHandler({com.razorpay.RazorpayException.class, org.springframework.web.client.RestClientException.class})
    ResponseEntity<?> provider() {
        return failure(502, "PAYMENT_PROVIDER_ERROR", "Payment provider unavailable");
    }

    @ExceptionHandler(AccessDeniedException.class)
    ResponseEntity<?> denied() {
        return failure(403, "ACCESS_DENIED", "Access denied");
    }

    @ExceptionHandler({IllegalArgumentException.class, org.json.JSONException.class,
            org.springframework.http.converter.HttpMessageNotReadableException.class,
            org.springframework.web.bind.ServletRequestBindingException.class,
            jakarta.validation.ConstraintViolationException.class, org.springframework.web.bind.MethodArgumentNotValidException.class,
            org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class})
    ResponseEntity<?> invalid() {
        return failure(400, "INVALID_REQUEST", "Check the request parameters");
    }

    @ExceptionHandler({IllegalStateException.class, org.springframework.dao.DataIntegrityViolationException.class,
            org.springframework.dao.ConcurrencyFailureException.class})
    ResponseEntity<?> conflict() {
        return failure(409, "APPOINTMENT_CONFLICT", "Check the appointment, payment and slot availability");
    }
}
