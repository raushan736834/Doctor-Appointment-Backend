package com.harsh.AppointDoctor.Services;

import com.harsh.AppointDoctor.Services.PaymentReconciler.Claim;
import com.harsh.AppointDoctor.Services.PaymentReconciler.Result;
import lombok.RequiredArgsConstructor;
import org.json.JSONObject;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(propagation=Propagation.NEVER)
public class PaymentReconciliationService {
    private final RazorpayGateway gateway;

    public Result inspect(Claim c) {
        var list=gateway.payments(c.order());
        var items=list.getJSONArray("items");
        if (list.getInt("count")!=items.length()) return Result.review("INCOMPLETE_ORDER");
        JSONObject capture=null;
        boolean authorized=false;
        for (int i=0;i<items.length();i++) {
            var item=items.getJSONObject(i);
            if (!c.order().equals(item.optString("order_id"))) return Result.review("ORDER_MISMATCH");
            if ("refunded".equals(item.optString("status"))) return Result.review("EXTERNAL_REFUND");
            String state=item.getString("status");
            if ("failed".equals(state) || "created".equals(state)) continue;
            if ("authorized".equals(state)) {
                if (!PaymentService.matchesAmount(item,c.amount()) || !"INR".equals(item.optString("currency")))
                    return Result.review("AUTHORIZATION_MISMATCH");
                authorized=true;
                continue;
            }
            if (!"captured".equals(state)) return Result.review("UNKNOWN_PAYMENT_STATUS");
            if (capture!=null || !PaymentService.matchesAmount(item,c.amount())
                    || !"INR".equals(item.optString("currency")) || !item.optString("id").matches("pay_[A-Za-z0-9]+")
                    || item.getBigDecimal("amount_refunded").signum()!=0)
                return Result.review("CAPTURE_MISMATCH");
            capture=item;
        }
        if (authorized && capture!=null) return Result.review("MULTIPLE_PAYMENT_ATTEMPTS");
        if (authorized && c.overdue()) return Result.review("STALE_AUTHORIZATION");
        return new Result(capture,null,null,null);
    }

}
