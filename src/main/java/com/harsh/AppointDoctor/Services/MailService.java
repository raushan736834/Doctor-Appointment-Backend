package com.harsh.AppointDoctor.Services;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

@lombok.extern.slf4j.Slf4j
@Service
public class MailService {
    @Autowired
    private JavaMailSender mailSender;

    public void sendSimpleEmail (String toEmail, String subject, String body){
        if (WalkIn.unlinked(toEmail)) return;
        try{
            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom("try.harsh95@gmail.com");
            message.setTo(toEmail);
            message.setSubject(subject);
            message.setText(body);

            mailSender.send(message);

            
        } catch(MailException e) {
            log.warn("Email delivery failed ({})", e.getClass().getSimpleName());
        }
    }
}
