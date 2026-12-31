package com.harsh.AppointDoctor.Services;

import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.spec.*;
import java.util.Base64;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE;

@Component
public class ClinicalSignature {
    private final PrivateKey signing;
    private final PublicKey verification;

    public ClinicalSignature(@Value("${CONSULTATION_PRIVATE_KEY:}") String privateKey,
                             @Value("${CONSULTATION_PUBLIC_KEY:}") String publicKey) throws GeneralSecurityException {
        var keys=KeyFactory.getInstance("Ed25519");
        signing=privateKey.isBlank()?null:keys.generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(privateKey)));
        verification=publicKey.isBlank()?null:keys.generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(publicKey)));
        if(ready()&&!verify("configuration",sign("configuration")))throw new IllegalStateException("Consultation key mismatch");
    }
    public boolean ready(){return signing!=null&&verification!=null;}
    public String sign(String payload){
        if(!ready())throw unavailable();
        try{
            var signature=Signature.getInstance("Ed25519");
            signature.initSign(signing);
            signature.update(payload.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(signature.sign());
        }catch(GeneralSecurityException e){throw unavailable();}
    }
    public boolean verify(String payload,String seal){
        if(verification==null)throw unavailable();
        try{
            var signature=Signature.getInstance("Ed25519");
            signature.initVerify(verification);
            signature.update(payload.getBytes(StandardCharsets.UTF_8));
            return signature.verify(Base64.getDecoder().decode(seal));
        }catch(GeneralSecurityException|IllegalArgumentException invalid){return false;}
    }
    private ResponseStatusException unavailable(){
        return new ResponseStatusException(SERVICE_UNAVAILABLE,"Clinical signing unavailable");
    }
}
