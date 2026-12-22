package com.harsh.AppointDoctor.Services;

import com.harsh.AppointDoctor.Services.PaymentReconciler.Claim;
import com.harsh.AppointDoctor.Services.PaymentReconciler.Result;
import lombok.RequiredArgsConstructor;
import org.json.JSONObject;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import static com.harsh.AppointDoctor.Enums.RefundStatus.*;

@Service
@RequiredArgsConstructor
@Transactional(propagation=Propagation.NEVER)
public class RefundReconciliationService {
    private final RazorpayGateway gateway;

    public Result inspect(Claim c, java.util.function.BooleanSupplier reserveAttempt) {
        if (c.refund()!=null) return refundResult(c,gateway.refund(c.refund()));

        // Even the first attempt might follow a crashed worker or an external refund.
        var list=gateway.refunds(c.payment());
        var items=list.getJSONArray("items");
        if (list.getInt("count")!=items.length() || items.length()>1) return Result.review("MULTIPLE_REFUNDS");
        if (items.length()==1) return refundResult(c,items.getJSONObject(0));
        if (c.readOnly()) return Result.review("REFUND_NOT_FOUND");
        var payment=gateway.payment(c.payment());
        if (!c.payment().equals(payment.optString("id")) || !"captured".equals(payment.optString("status"))
                || !"INR".equals(payment.optString("currency")) || !PaymentService.matchesAmount(payment,c.amount())
                || (c.order()!=null && !c.order().equals(payment.optString("order_id")))
                || payment.getBigDecimal("amount_refunded").signum()!=0)
            return Result.review("CAPTURE_MISMATCH");

        if (!reserveAttempt.getAsBoolean()) return Result.review("LEASE_EXPIRED");
        return refundResult(c,gateway.submit(c.payment(),c.amount(),c.key()));
    }

    private Result refundResult(Claim c,JSONObject refund) {
        String id=refund.optString("id");
        if (!id.matches("rfnd_[A-Za-z0-9]+") || (c.refund()!=null && !c.refund().equals(id))
                || !c.payment().equals(refund.optString("payment_id"))
                || !"INR".equals(refund.optString("currency")) || !PaymentService.matchesAmount(refund,c.amount()))
            return Result.review("REFUND_MISMATCH");
        return switch(refund.optString("status")) {
            case "processed" -> new Result(null,id,COMPLETED,null);
            case "pending" -> new Result(null,id,INITIATED,null);
            case "failed" -> new Result(null,id,FAILED,"PROVIDER_FAILED");
            default -> Result.review("UNKNOWN_REFUND_STATUS");
        };
    }

}
