package com.harsh.AppointDoctor.Services;

import com.harsh.AppointDoctor.Models.*;
import jakarta.persistence.*;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@Service
@RequiredArgsConstructor
public class NotificationPreferences {
    private final EntityManager db;
    private final AnnouncementGateway gateway;
    public record Update(@NotNull Boolean announcements, @NotNull Boolean emailAlert, @NotNull Boolean smsAlert) {}
    public record View(boolean announcements, boolean emailAlert, boolean smsAlert, boolean smsAvailable) {}

    public View read(String email) {
        var pref=db.find(NotificationPreference.class,email);
        return view(pref==null?new NotificationPreference():pref);
    }
    private View view(NotificationPreference pref) {
        return new View(pref.isAnnouncements(),pref.isEmailAlert(),pref.isSmsAlert(),gateway.smsAvailable());
    }
    @Transactional
    public View save(String email,Update input) {
        if(input.smsAlert()&&!gateway.smsAvailable())throw new ResponseStatusException(BAD_REQUEST);
        db.find(Users.class,email,LockModeType.PESSIMISTIC_WRITE);
        var pref=db.find(NotificationPreference.class,email);
        if(pref==null){
            pref=new NotificationPreference();
            pref.setEmail(email);
            db.persist(pref);
        }
        pref.setAnnouncements(input.announcements());
        pref.setEmailAlert(input.announcements()&&input.emailAlert());
        pref.setSmsAlert(input.announcements()&&input.smsAlert());
        return view(pref);
    }
}
