package com.harsh.AppointDoctor.Controllers;

import com.harsh.AppointDoctor.DTOs.ApiResponse;
import com.harsh.AppointDoctor.Services.Earnings;
import com.harsh.AppointDoctor.Services.FinancialDocuments;
import java.time.LocalDate;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequiredArgsConstructor
public class EarningsController {
    private static final String ROOT = "/appointment/doctor/earnings";
    private final Earnings earnings;

    private ResponseEntity<?> result(Object value) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.success(value, "OK", 200));
    }

    @GetMapping(ROOT)
    public ResponseEntity<?> report(Authentication actor, @RequestParam(required=false) LocalDate date,
                                    @RequestParam(defaultValue="MONTH") Earnings.Period period) {
        return result(earnings.report(actor, date, period));
    }

    @PostMapping(ROOT + "/cash/{id}")
    public ResponseEntity<?> collect(Authentication actor, @PathVariable UUID id,
                                     @RequestBody Earnings.CollectionRequest input) {
        return result(earnings.collect(actor, id, input));
    }

    @GetMapping(ROOT + "/statement/{format}")
    public ResponseEntity<byte[]> export(Authentication actor, @PathVariable String format,
                                         @RequestParam LocalDate date, @RequestParam Earnings.Period period) {
        var report = earnings.report(actor, date, period);
        String name = "collections-" + report.range().start() + "-" + report.range().end();
        return switch (format) {
            case "csv" -> file(name + ".csv", "text/csv;charset=UTF-8", FinancialDocuments.csv(report));
            case "pdf" -> file(name + ".pdf", "application/pdf", FinancialDocuments.statement(report));
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        };
    }

    @GetMapping(ROOT + "/cash/{id}")
    public ResponseEntity<byte[]> doctorReceipt(Authentication actor, @PathVariable UUID id) {
        return file("cash-receipt.pdf", "application/pdf", earnings.receipt(actor, id, true));
    }

    @GetMapping("/appointment/user/appointments/{id}/cash-receipt")
    public ResponseEntity<byte[]> patientReceipt(Authentication actor, @PathVariable UUID id) {
        return file("cash-receipt.pdf", "application/pdf", earnings.receipt(actor, id, false));
    }

    private ResponseEntity<byte[]> file(String name, String type, byte[] content) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.parseMediaType(type))
            .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(name).build().toString())
            .body(content);
    }
}
