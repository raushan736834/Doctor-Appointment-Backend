package com.harsh.AppointDoctor.Controllers;

import com.harsh.AppointDoctor.DTOs.ApiResponse;
import com.harsh.AppointDoctor.Enums.RefundStatus;
import jakarta.persistence.EntityManager;
import java.security.Principal;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
public class PaymentHistoryController {
    private final EntityManager db;
    public record Entry(String receiptId,Integer amountPaise,Long capturedAtMs,RefundStatus refundStatus) {}

    @GetMapping("/api/payment/history")
    public ApiResponse<?> history(Principal actor,@RequestParam(defaultValue="0") int page) {
        if(page<0 || page>1000000) throw new IllegalArgumentException("Invalid page");
        var rows=db.createQuery("""
            select p.receiptId,p.amountPaise,p.capturedAtMs,p.refundStatus
            from Payment p left join p.appointmentBooking b
            where (p.checkoutOwner=:email or (p.checkoutOwner is null and b.email=:email))
            and p.paymentId is not null and p.capturedAtMs is not null
            order by p.capturedAtMs desc,p.receiptId
            """,Entry.class).setParameter("email",actor.getName())
            .setFirstResult(page*20).setMaxResults(21).getResultList();
        return ApiResponse.success(java.util.Map.of("content",rows.stream().limit(20).toList(),
                "last",rows.size()<=20),"Online payments",200);
    }
}
