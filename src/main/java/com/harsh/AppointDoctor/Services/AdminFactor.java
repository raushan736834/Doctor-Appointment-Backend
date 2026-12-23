package com.harsh.AppointDoctor.Services;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.apache.commons.codec.binary.Base32;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

// RFC 6238, 30-second periods and six digits. Secrets are provisioned outside the login flow.
@Service
public class AdminFactor {
    private final Map<String,byte[]> keys=new HashMap<>();
    private final StringRedisTemplate redis;
    private final Clock clock;
    public AdminFactor(StringRedisTemplate redis,Clock clock,@Value("${admin.totp}") String entries){
        this.redis=redis;
        this.clock=clock;
        Set<String> unique=new HashSet<>();
        for(String entry:entries.split(",")){
            if(entry.isBlank())continue;
            String[] pair=entry.trim().split("=",2);
            if(pair.length!=2 || !pair[1].matches("[A-Z2-7]{32}") || !unique.add(pair[1])
                    || keys.putIfAbsent(pair[0].strip().toLowerCase(Locale.ROOT),new Base32().decode(pair[1]))!=null)
                throw new IllegalArgumentException("Invalid or reused administrator TOTP configuration");
        }
    }
    public boolean verify(String account,String code){
        String email=account.toLowerCase(Locale.ROOT);
        byte[] key=keys.get(email);
        if(key==null||code==null||!code.matches("[0-9]{6}"))return false;
        long now=clock.instant().getEpochSecond()/30;
        var values=redis.opsForValue();
        String throttle="admin:attempt:"+email+":"+now/10;
        Long tries=values.increment(throttle);
        if(tries==null||tries>5)return false;
        if(tries==1)redis.expire(throttle,Duration.ofMinutes(6));
        for(long step=now-1;step<=now+1;step++){
            if(MessageDigest.isEqual(value(key,step),code.getBytes(StandardCharsets.US_ASCII))){
                boolean claimed=Boolean.TRUE.equals(values.setIfAbsent("admin:used:"+email+":"+step,"1",Duration.ofMinutes(2)));
                if(claimed)redis.delete(throttle);
                return claimed;
            }
        }
        return false;
    }
    private byte[] value(byte[] key,long step){
        try{
            Mac mac=Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(key,"HmacSHA1"));
            byte[] hash=mac.doFinal(ByteBuffer.allocate(8).putLong(step).array());
            int number=ByteBuffer.wrap(hash).getInt(hash[hash.length-1]&15)&0x7fffffff;
            return String.format(Locale.ROOT,"%06d",number%1000000).getBytes(StandardCharsets.US_ASCII);
        }catch(GeneralSecurityException failure){throw new IllegalStateException(failure);}
    }
}
