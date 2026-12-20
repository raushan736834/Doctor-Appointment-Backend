package com.harsh.AppointDoctor.config;

import java.time.Clock;
import java.time.ZoneId;
import org.springframework.context.annotation.*;
import org.springframework.beans.factory.annotation.Value;

@Configuration
public class ClinicTime {
    @Bean
    Clock clinicClock(@Value("${clinic.zone:Asia/Kolkata}") String zone) {
        return Clock.system(ZoneId.of(zone));
    }
}
