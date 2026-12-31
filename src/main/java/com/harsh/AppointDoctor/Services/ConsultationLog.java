package com.harsh.AppointDoctor.Services;

import com.harsh.AppointDoctor.Models.ConsultationAudit;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service @RequiredArgsConstructor
public class ConsultationLog {
    private final EntityManager db;
    private final Clock clock;
    @Transactional(propagation=Propagation.REQUIRES_NEW)
    public void denied(UUID visit,String actor){write(visit,actor,"DENIED");}
    @Transactional
    public void write(UUID visit,String actor,String operation){
        db.persist(new ConsultationAudit(UUID.randomUUID().toString(),visit,actor,operation,clock.millis()));
    }
}
