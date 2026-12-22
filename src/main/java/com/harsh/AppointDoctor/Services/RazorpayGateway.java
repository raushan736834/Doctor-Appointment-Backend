package com.harsh.AppointDoctor.Services;

import java.util.UUID;
import org.json.JSONObject;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

@Component
public class RazorpayGateway {
    private static final String API = "https://api.razorpay.com/v1";
    private final RestTemplate http;
    private final String key;
    private final String secret;

    public RazorpayGateway(@Qualifier("razorpayHttp") RestTemplate http,
            @Value("${razorpay.key.id}") String key, @Value("${razorpay.key.secret}") String secret) {
        this.http = http;
        this.key = key;
        this.secret = secret;
    }

    private JSONObject call(String path, JSONObject body, String retryKey) {
        var headers = new HttpHeaders();
        headers.setBasicAuth(key, secret);
        if (retryKey != null) headers.set("X-Refund-Idempotency", retryKey);
        if (body != null) headers.setContentType(MediaType.APPLICATION_JSON);
        var request = new HttpEntity<>(body == null ? null : body.toString(), headers);
        var response = http.exchange(API + path, body == null ? HttpMethod.GET : HttpMethod.POST,
                request, String.class);
        if (!response.getStatusCode().is2xxSuccessful() || response.getBody() == null)
            throw new org.springframework.web.client.RestClientException("Missing provider response");
        return new JSONObject(response.getBody());
    }

    public JSONObject createOrder(int amount) {
        return call("/orders", new JSONObject().put("amount", amount).put("currency", "INR")
                .put("receipt", UUID.randomUUID().toString()).put("payment_capture", 1), null);
    }
    public JSONObject payment(String id) { return call("/payments/" + id, null, null); }
    public JSONObject payments(String order) { return call("/orders/" + order + "/payments", null, null); }
    public JSONObject refund(String id) { return call("/refunds/" + id, null, null); }
    public JSONObject refunds(String payment) {
        return call("/payments/" + payment + "/refunds?count=100", null, null);
    }
    public JSONObject submit(String payment, int amount, String key) {
        return call("/payments/" + payment + "/refund", new JSONObject().put("amount", amount), key);
    }
}
