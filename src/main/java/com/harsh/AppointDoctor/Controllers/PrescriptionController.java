package com.harsh.AppointDoctor.Controllers;

import com.harsh.AppointDoctor.DTOs.ApiResponse;
import com.harsh.AppointDoctor.Services.Prescriptions;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
public class PrescriptionController {
    private static final String DOCTOR = "/appointment/doctor/consultations/{id}/prescription";
    private static final String PATIENT = "/appointment/user/appointments/{id}/prescription";
    private static final String TEMPLATES = "/appointment/doctor/prescription-templates";
    private final Prescriptions service;

    @GetMapping(DOCTOR)
    public ResponseEntity<?> workspace(@PathVariable UUID id, Authentication actor) {
        return result(service.workspace(id, actor));
    }

    @PostMapping(DOCTOR + "/authorize")
    public ResponseEntity<?> authorize(@PathVariable UUID id, Authentication actor, @RequestBody Prescriptions.Change request) {
        return result(service.change(id, actor, request, false));
    }

    @PostMapping(DOCTOR + "/revoke")
    public ResponseEntity<?> revoke(@PathVariable UUID id, Authentication actor, @RequestBody Prescriptions.Change request) {
        return result(service.change(id, actor, request, true));
    }

    @GetMapping(PATIENT)
    public ResponseEntity<?> history(@PathVariable UUID id, Authentication actor) {
        return result(service.patientHistory(id, actor));
    }

    @GetMapping(PATIENT + "/{version}/pdf")
    public ResponseEntity<byte[]> patientPdf(@PathVariable UUID id, @PathVariable int version, Authentication actor) {
        return pdf(service.download(id, version, actor, false), version);
    }

    @GetMapping(DOCTOR + "/{version}/pdf")
    public ResponseEntity<byte[]> doctorPdf(@PathVariable UUID id, @PathVariable int version, Authentication actor) {
        return pdf(service.download(id, version, actor, true), version);
    }

    @PostMapping("/api/public/prescriptions/verify")
    public ResponseEntity<?> verify(@RequestBody Verification request) {
        return result(service.verify(request.code()));
    }

    public record Verification(UUID code) {}

    @GetMapping(TEMPLATES)
    public ResponseEntity<?> templates(Authentication actor) {
        return result(service.templates(actor));
    }

    @PostMapping(TEMPLATES)
    public ResponseEntity<?> createTemplate(Authentication actor, @RequestBody Prescriptions.TemplateInput input) {
        return result(service.template(actor, input));
    }

    @DeleteMapping(TEMPLATES + "/{id}")
    public ResponseEntity<?> deleteTemplate(Authentication actor, @PathVariable UUID id) {
        service.deleteTemplate(actor, id);
        return ResponseEntity.noContent().build();
    }

    private ResponseEntity<?> result(Object value) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.success(value, "OK", 200));
    }

    private ResponseEntity<byte[]> pdf(byte[] bytes, int version) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_PDF)
            .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                .filename("HeyDoctor-prescription-v" + version + ".pdf").build().toString())
            .header("X-Content-Type-Options", "nosniff").body(bytes);
    }
}
