package com.harsh.AppointDoctor.Services;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.harsh.AppointDoctor.Enums.AppointmentStatus;
import com.harsh.AppointDoctor.Models.*;
import com.harsh.AppointDoctor.Repo.AppointmentBookingRepo;
import jakarta.persistence.*;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@Service
@Transactional
@RequiredArgsConstructor
public class Prescriptions {
    private final EntityManager db;
    private final AppointmentBookingRepo visits;
    private final Consultations consultations;
    private final DoctorAppointmentService doctors;
    private final ClinicalSignature signature;
    private final ConsultationLog audit;
    private final NotificationService notifications;
    private final PrescriptionPdf pdf;
    private final ObjectMapper json;
    private final Clock clock;

    public record Medicine(String name, String strength, String dosage, String frequency, String duration,
                           String instructions) {}
    public record Form(List<Medicine> medicines, String advice, LocalDate followUp) {}
    public record Change(Integer expectedVersion, Form form, boolean attest, String reason) {}
    public record Record(String purpose, String code, UUID visit, String patientId, String patient,
                         String doctorId, String doctor, String signer, String registration, String council,
                         String zone, int version, long issuedAt, boolean revoked, String reason,
                         String priorSeal, Form form) {}
    public record Reference(long issuedAt, Form form) {}
    public record Workspace(List<Record> history, List<Reference> previous, boolean ready,
                            String patient, String registration, String council) {}
    public record PatientVersion(int version, long issuedAt, String status) {}
    public record TemplateInput(String name, Form form) {}
    public record Template(String id, String name, Form form) {}

    static void validateForm(Form form) {
        require(form != null && form.medicines() != null && !form.medicines().isEmpty()
            && form.medicines().size() <= 20, "Enter between 1 and 20 medicines");
        for (var medicine : form.medicines()) {
            require(medicine != null && required(medicine.name(), 120) && required(medicine.strength(), 100)
                && required(medicine.dosage(), 100) && required(medicine.frequency(), 120)
                && required(medicine.duration(), 100) && required(medicine.instructions(), 500),
                "Complete every field for each medicine");
        }
        require(text(form.advice(), 2000), "Additional advice is too long or contains invalid characters");
    }

    private static boolean text(String text, int limit) {
        return text == null || text.length() <= limit &&
            text.codePoints().noneMatch(c -> Character.isISOControl(c) && c != '\n' && c != '\r' && c != '\t');
    }

    private static boolean required(String value, int limit) {
        return value != null && !value.isBlank() && text(value, limit);
    }

    private static void require(boolean valid, String message) {
        if (!valid) throw new ResponseStatusException(BAD_REQUEST, message);
    }

    private ResponseStatusException inaccessible(UUID visit, Authentication actor) {
        audit.denied(visit, actor.getName());
        return new ResponseStatusException(NOT_FOUND);
    }

    private AppointmentBooking doctorVisit(UUID id, Authentication actor, boolean lock) {
        String doctor = doctors.extractDoctorId(actor);
        var visit = (lock ? visits.lockById(id) : visits.findById(id))
            .orElseThrow(() -> inaccessible(id, actor));
        if (!doctor.equals(doctorId(visit))) throw inaccessible(id, actor);
        if (visit.getStatus() != AppointmentStatus.COMPLETED || visit.getPatientIdentityId() == null
            || consultations.open(id, actor).history().isEmpty()) {
            throw new ResponseStatusException(CONFLICT, "A signed consultation is required");
        }
        return visit;
    }

    private String doctorId(AppointmentBooking visit) {
        return visit.getSlot().getDoctor().getDoctorId();
    }

    private AppointmentBooking patientVisit(UUID id, Authentication actor) {
        var visit = visits.findByAppointmentIdAndEmail(id, actor.getName())
            .orElseThrow(() -> inaccessible(id, actor));
        if (visit.getStatus() != AppointmentStatus.COMPLETED) throw inaccessible(id, actor);
        return visit;
    }

    private List<PrescriptionRevision> revisions(UUID visit) {
        return db.createQuery("from PrescriptionRevision r where r.visitId=:visit order by r.revision",
                PrescriptionRevision.class).setParameter("visit", visit).getResultList();
    }

    private List<Record> history(AppointmentBooking visit, List<PrescriptionRevision> rows) {
        var result = new ArrayList<Record>();
        String prior = null;
        for (var row : rows) {
            var entry = read(row);
            if (!Objects.equals(entry.patientId(), visit.getPatientIdentityId())
                || !entry.doctorId().equals(doctorId(visit))
                || entry.version() != result.size() + 1 || !Objects.equals(entry.priorSeal(), prior)) {
                throw new ResponseStatusException(CONFLICT, "Prescription history could not be verified");
            }
            result.add(entry);
            prior = row.seal;
        }
        return result;
    }

    private Record read(PrescriptionRevision row) {
        if (!signature.verify(row.payload, row.seal)) {
            throw new ResponseStatusException(CONFLICT, "Prescription signature could not be verified");
        }
        Record entry = decode(row.payload, Record.class);
        if (!"heydoctor-prescription-v1".equals(entry.purpose()) || !row.id.equals(entry.code())
            || !row.visitId.equals(entry.visit()) || row.revision != entry.version()) {
            throw new ResponseStatusException(CONFLICT, "Prescription signature could not be verified");
        }
        return entry;
    }

    private boolean registered(AppointmentBooking visit) {
        var professional = visit.getSlot().getDoctor().getProfessional();
        return professional != null && required(professional.getMedicalLicenseNumber(), 255)
            && required(professional.getMedicalCouncil(), 255);
    }

    public Workspace workspace(UUID id, Authentication actor) {
        var visit = doctorVisit(id, actor, false);
        var entries = history(visit, revisions(id));
        var previousVisits = db.createQuery("""
                select distinct a from AppointmentBooking a, PrescriptionRevision r
                where r.visitId=a.appointmentId and r.revision=1 and a.appointmentId<>:id
                  and a.patientIdentityId=:patient and a.slot.doctor.doctorId=:doctor
                  and a.status=:status order by a.completedAt desc
                """, AppointmentBooking.class).setParameter("id", id)
            .setParameter("patient", visit.getPatientIdentityId()).setParameter("doctor", doctorId(visit))
            .setParameter("status", AppointmentStatus.COMPLETED).setMaxResults(10).getResultList();
        var previous = new ArrayList<Reference>();
        for (var past : previousVisits) {
            var record = history(past, revisions(past.getAppointmentId())).getLast();
            if (!record.revoked()) previous.add(new Reference(record.issuedAt(), record.form()));
        }
        audit.write(id, actor.getName(), "RX_READ");
        var professional = visit.getSlot().getDoctor().getProfessional();
        return new Workspace(entries, previous, signature.ready() && registered(visit),
            visit.getFullName(), professional == null ? null : professional.getMedicalLicenseNumber(),
            professional == null ? null : professional.getMedicalCouncil());
    }

    public PatientVersion change(UUID id, Authentication actor, Change request, boolean revoke) {
        var visit = doctorVisit(id, actor, true);
        var rows = revisions(id);
        var history = history(visit, rows);
        int current = history.size();
        require(request != null && request.expectedVersion() != null && request.attest(),
            "Review and confirm before authorizing");
        if (request.expectedVersion() != current) {
            throw new ResponseStatusException(CONFLICT, "Prescription changed. Reload to review the latest version");
        }
        if (revoke && (current == 0 || history.getLast().revoked())) {
            throw new ResponseStatusException(CONFLICT, "There is no active prescription to revoke");
        }
        if (current > 0) require(required(request.reason(), 500), "Enter a correction or revocation reason");
        Form form = revoke ? history.getLast().form() : request.form();
        if (!revoke) {
            validateForm(form);
            require(form.followUp() == null || !form.followUp().isBefore(LocalDate.now(clock)),
                "Follow-up must be today or a future date");
            require(registered(visit), "Complete your medical registration details before authorizing");
        }
        var clinician = visit.getSlot().getDoctor();
        var record = new Record("heydoctor-prescription-v1", UUID.randomUUID().toString(), id,
            visit.getPatientIdentityId(), visit.getFullName(), doctorId(visit),
            (Objects.toString(clinician.getFirstName(), "") + " " +
                Objects.toString(clinician.getLastName(), "")).strip(), actor.getName(),
            revoke ? history.getLast().registration() : clinician.getProfessional().getMedicalLicenseNumber(),
            revoke ? history.getLast().council() : clinician.getProfessional().getMedicalCouncil(),
            clock.getZone().getId(), current + 1, clock.millis(), revoke,
            current == 0 ? null : request.reason().strip(), rows.isEmpty() ? null : rows.getLast().seal, form);
        if (!revoke) pdf.render(record);
        var row = new PrescriptionRevision();
        row.id = record.code();
        row.visitId = id;
        row.revision = record.version();
        row.payload = encode(record);
        row.seal = signature.sign(row.payload);
        db.persist(row);
        audit.write(id, actor.getName(), revoke ? "RX_REVOKE" : current == 0 ? "RX_ISSUE" : "RX_CORRECT");
        notifications.sendNotification(visit.getEmail(), revoke ? "Prescription revoked" :
            current == 0 ? "Prescription available" : "Prescription corrected",
            "Open My Appointments to view the latest prescription status.", visit.getStatus(), id.toString());
        return new PatientVersion(record.version(), record.issuedAt(), revoke ? "REVOKED" : "ACTIVE");
    }

    public List<PatientVersion> patientHistory(UUID id, Authentication actor) {
        var visit = patientVisit(id, actor);
        var history = history(visit, revisions(id));
        audit.write(id, actor.getName(), "RX_PATIENT_READ");
        return history.stream().map(r -> new PatientVersion(r.version(), r.issuedAt(),
            status(r, history))).toList();
    }

    public byte[] download(UUID id, int version, Authentication actor, boolean doctor) {
        var visit = doctor ? doctorVisit(id, actor, false) : patientVisit(id, actor);
        var history = history(visit, revisions(id));
        if (history.isEmpty() || history.getLast().revoked() || version != history.size()) {
            throw new ResponseStatusException(NOT_FOUND);
        }
        var bytes = pdf.render(history.getLast());
        audit.write(id, actor.getName(), "RX_DOWNLOAD");
        return bytes;
    }

    public Map<String, String> verify(UUID code) {
        require(code != null, "Enter a verification code");
        var result = db.find(PrescriptionRevision.class, code.toString());
        if (result == null) return Map.of("status", "UNKNOWN");
        var visit = visits.findById(result.visitId)
            .orElseThrow(() -> new ResponseStatusException(CONFLICT, "Prescription record unavailable"));
        var history = history(visit, revisions(result.visitId));
        return Map.of("status", status(history.get(result.revision - 1), history));
    }

    private String status(Record record, List<Record> history) {
        if (record.revoked()) return "REVOKED";
        if (record.version() == history.size()) return "ACTIVE";
        return history.get(record.version()).revoked() ? "REVOKED" : "SUPERSEDED";
    }

    public List<Template> templates(Authentication actor) {
        return db.createQuery("from PrescriptionTemplate t where t.doctorId=:owner order by t.name", PrescriptionTemplate.class)
            .setParameter("owner", doctors.extractDoctorId(actor)).setMaxResults(100).getResultList()
            .stream().map(t -> new Template(t.id, t.name, decode(t.body, Form.class))).toList();
    }

    public Template template(Authentication actor, TemplateInput input) {
        String owner = doctors.extractDoctorId(actor);
        require(input != null && required(input.name(), 80), "Enter a template name");
        validateForm(input.form());
        var entry = new PrescriptionTemplate();
        entry.id = UUID.randomUUID().toString();
        entry.doctorId = owner;
        entry.name = input.name().strip();
        Form reusable = new Form(input.form().medicines(), null, null);
        entry.body = encode(reusable);
        db.persist(entry);
        db.flush();
        return new Template(entry.id, entry.name, reusable);
    }

    public void deleteTemplate(Authentication actor, UUID id) {
        String owner = doctors.extractDoctorId(actor);
        int deleted = db.createQuery("delete from PrescriptionTemplate t where t.id=:id and t.doctorId=:owner")
            .setParameter("id", id.toString()).setParameter("owner", owner).executeUpdate();
        if (deleted == 0) throw new ResponseStatusException(NOT_FOUND);
    }

    private String encode(Object data) {
        try { return json.writeValueAsString(data); }
        catch (JsonProcessingException e) { throw new IllegalStateException("Cannot encode prescription", e); }
    }

    private <T> T decode(String payload, Class<T> type) {
        try { return json.readValue(payload, type); }
        catch (JsonProcessingException e) { throw new IllegalStateException("Cannot decode prescription", e); }
    }
}
