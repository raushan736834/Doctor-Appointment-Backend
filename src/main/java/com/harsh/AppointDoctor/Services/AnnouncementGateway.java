package com.harsh.AppointDoctor.Services;

import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.Map;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class AnnouncementGateway {
    private final JavaMailSender mail;
    private final ObjectMapper json;
    @Value("${spring.mail.username}") private String from;
    @Value("${notifications.sms.url:}") private String endpoint;
    @Value("${notifications.sms.token:}") private String token;
    private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    private static final String TEXT="You have a new HeyDoctor announcement. Sign in to read it in Notifications.";

    public boolean smsAvailable(){
        return endpoint.startsWith("https://") && !token.isBlank();
    }

    public void send(String channel,String email,String key) throws Exception {
        if("EMAIL".equals(channel)){
            var message=new SimpleMailMessage();
            message.setFrom(from);
            message.setTo(email);
            message.setSubject("New HeyDoctor announcement");
            message.setText(TEXT);
            mail.send(message);
            return;
        }
        // The operator's gateway resolves the account to an opted-in, verified phone.
        if(!"SMS".equals(channel)||!smsAvailable())throw new IllegalStateException();
        var request=HttpRequest.newBuilder(URI.create(endpoint)).timeout(Duration.ofSeconds(5))
            .header("Authorization","Bearer "+token).header("Content-Type","application/json")
            .header("Idempotency-Key",key)
            .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(Map.of("accountEmail",email,"message",TEXT))))
            .build();
        int status=http.send(request,HttpResponse.BodyHandlers.discarding()).statusCode();
        if(status/100!=2)throw new IllegalStateException("SMS gateway rejected delivery");
    }
}
