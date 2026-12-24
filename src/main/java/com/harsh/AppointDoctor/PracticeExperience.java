package com.harsh.AppointDoctor;

import java.time.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

public final class PracticeExperience {
    private PracticeExperience() {}
    private static LocalDate today() { return LocalDate.now(ZoneId.of("Asia/Kolkata")); }

    public static LocalDate requireStart(LocalDate date) {
        if (date == null || date.isAfter(today()) || date.getYear() < 1000)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enter a valid practice start date through today");
        return date;
    }

    public static String years(LocalDate start, String legacy) {
        return start == null ? legacy : completed(start, today());
    }

    static String completed(LocalDate start, LocalDate today) {
        return Integer.toString(Period.between(start, today).getYears());
    }
}
