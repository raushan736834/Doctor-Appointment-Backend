package com.harsh.AppointDoctor.Services;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import org.springframework.stereotype.Component;

@Component
public class PrescriptionPdf {
    public byte[] render(Prescriptions.Record record) {
        return TextPdf.render("Prescription", content(record));
    }

    private List<String> content(Prescriptions.Record r) {
        var format = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm z").withZone(ZoneId.of(r.zone()));
        var lines = new ArrayList<>(List.of(
            "Patient: " + r.patient(), "Prescriber: " + r.doctor(),
            "Registration: " + r.registration() + " (" + r.council() + ")",
            "Authorized: " + format.format(Instant.ofEpochMilli(r.issuedAt())) + "   Version " + r.version(),
            "Verification code: " + r.code(),
            "Check status at /verify-prescription on HeyDoctor.", ""));
        int number = 1;
        for (var medicine : r.form().medicines()) {
            lines.add(number++ + ". " + medicine.name() + " " + medicine.strength());
            lines.add("Dose: " + medicine.dosage() + "   Frequency: " + medicine.frequency()
                + "   Duration: " + medicine.duration());
            lines.add("Administration: " + medicine.instructions());
            lines.add("");
        }
        if (r.form().advice() != null && !r.form().advice().isBlank()) lines.add("Advice: " + r.form().advice());
        if (r.form().followUp() != null) lines.add("Follow-up date: " + r.form().followUp());
        return lines;
    }

}
