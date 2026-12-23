package com.harsh.AppointDoctor.Controllers;

import com.harsh.AppointDoctor.DTOs.ApiResponse;
import com.harsh.AppointDoctor.Enums.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.security.Principal;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequiredArgsConstructor
public class AdminRefundController {
    private final com.harsh.AppointDoctor.Services.AdminRefundService refunds;

    // The displayed amount is a stale-screen check only. The worker reads the capture.
    public record Request(@NotBlank @Size(max=255) String receiptId,
                          @NotNull @Positive Integer expectedPaise,
                          @NotBlank @Size(max=300) String reason) {}

    @PostMapping("/admin/appointments/{id}/full-refund")
    @ResponseStatus(ACCEPTED)
    @Transactional
    public ApiResponse<?> refund(@PathVariable UUID id, @Valid @RequestBody Request request, Principal actor) {
        refunds.queue(id,request.receiptId(),request.expectedPaise(),request.reason(),actor.getName());
        return ApiResponse.success(RefundStatus.QUEUED,"Full refund queued",202);
    }
}
