package com.harsh.AppointDoctor.Services;

import java.time.Duration;
import java.security.SecureRandom;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@Service
@RequiredArgsConstructor
public class DeskConsent {
    private final StringRedisTemplate redis;
    private final MailService mail;
    private final SecureRandom random = new SecureRandom();

    private String digest(String... fields) {
        try {
            var md=java.security.MessageDigest.getInstance("SHA-256");
            for(String field:fields){
                byte[] data=field.getBytes(java.nio.charset.StandardCharsets.UTF_8);
                md.update(java.nio.ByteBuffer.allocate(4).putInt(data.length).array());
                md.update(data);
            }
            return HexFormat.of().formatHex(md.digest());
        } catch(java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
    private String key(String actor, Long clinic, FrontDesk.Registration form) {
        return "desk:consent:" + digest(actor,clinic.toString(),form.email());
    }
    private String value(FrontDesk.Registration form, String code,String details) {
        return digest(form.name(),form.phone(),form.slot(),Boolean.toString(form.walkIn()),code,details);
    }
    void send(String actor,Long clinic,FrontDesk.Registration form,String details) {
        var values=redis.opsForValue();
        if(!Boolean.TRUE.equals(values.setIfAbsent("desk:limit:"+digest(form.email().toLowerCase(Locale.ROOT)),"1",Duration.ofMinutes(1))))
            throw new ResponseStatusException(TOO_MANY_REQUESTS);
        String code=Integer.toString(random.nextInt(10000000,100000000));
        values.set(key(actor,clinic,form),value(form,code,details),Duration.ofMinutes(5));
        mail.sendSimpleEmail(form.email(),"Confirm clinic booking",
            "Share code "+code+" only with the authorized booking administrator or front desk to authorize this cash booking for "+form.name()+
            " at "+details+". It expires in five minutes. New patients will receive a HeyDoctor account. "+
            "Use Forgot password to set your password. Never share a password reset code.");
    }
    void verify(String actor,Long clinic,FrontDesk.Registration form,String details) {
        if(form.code()==null || !form.code().matches("[0-9]{8}") ||
            !value(form,form.code(),details).equals(redis.opsForValue().getAndDelete(key(actor,clinic,form))))
            throw new ResponseStatusException(BAD_REQUEST,"Request a new booking code");
    }
}
