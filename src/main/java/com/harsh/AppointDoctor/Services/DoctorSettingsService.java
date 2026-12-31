package com.harsh.AppointDoctor.Services;

import com.harsh.AppointDoctor.DTOs.DoctorDTOs.ProfileEdits.*;
import com.harsh.AppointDoctor.Enums.AccountStatus;
import com.harsh.AppointDoctor.Enums.Days;
import com.harsh.AppointDoctor.Models.DoctorOnboarding.*;
import com.harsh.AppointDoctor.Repo.DoctorOnboardingRepo.DoctorRepo;
import com.harsh.AppointDoctor.Repo.UserRepo;
import java.time.Year;
import com.harsh.AppointDoctor.Models.CredentialReview;
import com.harsh.AppointDoctor.Models.AdminEvent;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@Service
@Transactional
@RequiredArgsConstructor
public class DoctorSettingsService {
    private final DoctorRepo doctors;
    private final ClinicSchedule schedule;
    private final com.harsh.AppointDoctor.Repo.SpecialistRepo catalog;
    private final UserRepo users;

    private Doctor profile(String email) {
        var doctor = doctors.lockProfile(email).orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
        if (doctor.getAccountStatus() != AccountStatus.COMPLETE)
            throw new ResponseStatusException(FORBIDDEN);
        return doctor;
    }

    public void personal(String email, Personal body) {
        Doctor d = profile(email);
        d.setFirstName(body.firstName().strip());
        d.setLastName(body.lastName().strip());
        d.setPhone(body.phone());
        d.setDob(body.dob().toString());
        d.setGender(body.gender());
        d.setAddress(body.address());
        d.setCity(body.city());
        d.setState(body.state());
        d.setPincode(body.pincode());
        // Omitted photo keeps the current bytes. Empty string explicitly removes it.
        if (body.profileImage() != null)
            d.setProfileImage(body.profileImage().isEmpty() ? null : photo(body.profileImage()));
        var account = users.findById(email).orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
        account.setFirstName(d.getFirstName());
        account.setLastName(d.getLastName());
    }

    private byte[] photo(String value) {
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(value);
        } catch (IllegalArgumentException invalid) {
            throw new ResponseStatusException(BAD_REQUEST);
        }
        if (bytes.length > 5 * 1024 * 1024) throw new ResponseStatusException(PAYLOAD_TOO_LARGE);
        try (var input = new javax.imageio.stream.MemoryCacheImageInputStream(new java.io.ByteArrayInputStream(bytes))) {
            var readers = javax.imageio.ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw new ResponseStatusException(BAD_REQUEST);
            var reader = readers.next();
            try {
                reader.setInput(input);
                if (!Set.of("JPEG","PNG","GIF").contains(reader.getFormatName().toUpperCase(Locale.ROOT))
                        || (long)reader.getWidth(0) * reader.getHeight(0) > 25000000)
                    throw new ResponseStatusException(BAD_REQUEST);
                reader.read(0);
            } finally {
                reader.dispose();
            }
        } catch (java.io.IOException | IllegalArgumentException invalid) {
            throw new ResponseStatusException(BAD_REQUEST);
        }
        return bytes;
    }

    private final jakarta.persistence.EntityManager db;
    private final com.fasterxml.jackson.databind.ObjectMapper mapper;

    record Credentials(Integer specialistId,String specialization,String subSpeciality,String medicalCouncil,String yearOfExp,java.time.LocalDate practiceStartDate) {}
    private Credentials current(DoctorProfessional p){
        return new Credentials(p.getCatalogEntry()==null?null:p.getCatalogEntry().getId(),p.getSpecialization(),
                p.getSubSpeciality(),p.getMedicalCouncil(),p.getPracticeStartDate()==null?p.getYearOfExp():null,p.getPracticeStartDate());
    }
    private Education currentEducation(Doctor d){
        return new Education(d.getDoctorEducation().stream().map(e->new Degree(e.getSchoolName(),e.getDegreeName(),e.getCompletionYear()))
                .sorted(Comparator.comparing(Degree::degreeName).thenComparing(Degree::schoolName).thenComparingInt(Degree::completionYear)).toList());
    }
    private String encode(Object value){
        try{return mapper.writeValueAsString(value);}
        catch(com.fasterxml.jackson.core.JsonProcessingException e){throw new IllegalStateException(e);}
    }
    private boolean stage(String email,String section,Object before,Object after){
        if(before.equals(after))return false;
        var open=db.createQuery("from CredentialReview r where r.email=:email and r.section=:section and r.decision='PENDING'",CredentialReview.class)
            .setParameter("email",email).setParameter("section",section).setLockMode(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE).getResultList();
        String proposal=encode(after);
        for(var prior:open){
            if(prior.getProposedJson().equals(proposal))return true;
            prior.setDecision("SUPERSEDED");
        }
        var row=new CredentialReview();
        row.setId(UUID.randomUUID().toString());
        row.setSection(section);
        row.setEmail(email);
        row.setSubmittedAt(System.currentTimeMillis());
        row.setPreviousJson(encode(before));
        row.setProposedJson(proposal);
        db.persist(row);
        db.persist(new AdminEvent(email,"CREDENTIAL_SUBMITTED",row.getId()));
        return true;
    }
    public boolean professional(String email,Professional body){
        var p=profile(email).getProfessional();
        if(p==null)throw new ResponseStatusException(CONFLICT);
        var entry=p.getCatalogEntry()!=null && body.specialization().equals(p.getSpecialization())
            ?p.getCatalogEntry():catalog.requireActive(body.specialization());
        if (p.getConsultationFees() != body.consultationFees()) {
            db.persist(new com.harsh.AppointDoctor.Models.FeeChange(p.getDoctor().getDoctorId(),
                p.getConsultationFees(), body.consultationFees(), System.currentTimeMillis()));
            p.setConsultationFees(body.consultationFees());
        }
        p.setCurrentHospital(body.currentHospital());
        p.setLanguageKnown(body.languageKnown());
        return stage(email,"Professional",current(p),new Credentials(entry.getId(),entry.getSpecialist(),
                body.subSpeciality(),body.medicalCouncil(),null,com.harsh.AppointDoctor.PracticeExperience.requireStart(body.practiceStartDate())));
    }
    public boolean education(String email,Education body){
        var doctor=profile(email);
        Set<Degree> seen=new HashSet<>();
        for(var degree:body.education()){
            if(degree.completionYear()>Year.now().getValue() || !seen.add(new Degree(
                    degree.schoolName().strip().toLowerCase(Locale.ROOT),degree.degreeName().strip().toLowerCase(Locale.ROOT),
                    degree.completionYear())))throw new ResponseStatusException(BAD_REQUEST);
        }
        var ordered=body.education().stream().map(e->new Degree(e.schoolName().strip(),e.degreeName().strip(),e.completionYear()))
            .sorted(Comparator.comparing(Degree::degreeName).thenComparing(Degree::schoolName).thenComparingInt(Degree::completionYear)).toList();
        return stage(email,"Education",currentEducation(doctor),new Education(ordered));
    }
    public List<CredentialReview> pending(int page){
        if(page<0 || page>1000000)throw new ResponseStatusException(BAD_REQUEST);
        return db.createQuery("from CredentialReview r where r.decision='PENDING' order by r.submittedAt,r.id",CredentialReview.class)
            .setFirstResult(page*20).setMaxResults(20).getResultList();
    }
    public List<CredentialReview> mine(String email){
        return db.createQuery("from CredentialReview r where r.email=:email order by r.submittedAt desc",CredentialReview.class)
                .setParameter("email",email).setMaxResults(10).getResultList();
    }
    public void decide(String id,String actor,boolean approve,String reason){
        var row=db.find(CredentialReview.class,id);
        if(row==null)throw new ResponseStatusException(NOT_FOUND);
        if(actor.equalsIgnoreCase(row.getEmail()))throw new ResponseStatusException(FORBIDDEN);
        if(!approve && (reason==null || reason.isBlank()))throw new ResponseStatusException(BAD_REQUEST);
        var doctor=profile(row.getEmail());
        db.refresh(row,jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
        if(!"PENDING".equals(row.getDecision()))throw new ResponseStatusException(CONFLICT);
        if(approve){
            try{
                if("Professional".equals(row.getSection())){
                    var p=doctor.getProfessional();
                    if(p==null || !mapper.readValue(row.getPreviousJson(),Credentials.class).equals(current(p)))throw new ResponseStatusException(CONFLICT);
                    var next=mapper.readValue(row.getProposedJson(),Credentials.class);
                    var spec=catalog.requireActive(next.specialization());
                    if(!spec.getId().equals(next.specialistId()))throw new ResponseStatusException(CONFLICT);
                    p.setCatalogEntry(spec);
                    p.setPracticeStartDate(next.practiceStartDate()==null?null:com.harsh.AppointDoctor.PracticeExperience.requireStart(next.practiceStartDate()));
                    p.setYearOfExp(next.yearOfExp());
                    p.setMedicalCouncil(next.medicalCouncil());
                    p.setSubSpeciality(next.subSpeciality());
                }else{
                    if(!row.getPreviousJson().equals(encode(currentEducation(doctor))))throw new ResponseStatusException(CONFLICT);
                    applyEducation(doctor,mapper.readValue(row.getProposedJson(),Education.class));
                }
            }catch(com.fasterxml.jackson.core.JsonProcessingException ex){throw new IllegalStateException(ex);}
        }
        row.setDecision(approve?"APPROVED":"REJECTED");
        row.setReviewer(actor);
        row.setReason(reason);
        row.setReviewedAt(System.currentTimeMillis());
        db.persist(new AdminEvent(actor,"CREDENTIAL_"+row.getDecision(),id,reason));
    }

    private void applyEducation(Doctor doctor,Education body) {
        var rows = doctor.getDoctorEducation();
        Set<Degree> seen = new HashSet<>();
        int i = 0;
        // The existing DTO has no IDs. Reuse owned rows and trim orphaned entries.
        for (Degree degree : body.education()) {
            var school = degree.schoolName().strip();
            var name = degree.degreeName().strip();
            int year = degree.completionYear();
            if (year > Year.now().getValue() || !seen.add(new Degree(school.toLowerCase(Locale.ROOT),
                    name.toLowerCase(Locale.ROOT), year))) throw new ResponseStatusException(BAD_REQUEST);
            if (i == rows.size()) {
                var item = new DoctorEducation();
                item.setDoctor(doctor);
                rows.add(item);
            }
            var row = rows.get(i++);
            row.setSchoolName(school);
            row.setDegreeName(name);
            row.setCompletionYear(year);
        }
        while (rows.size() > i) rows.remove(rows.size() - 1);
    }

    public void clinic(String email, Clinic body) {
        var owner = profile(email);
        var c = owner.getClinicInfos();
        if (c == null) throw new ResponseStatusException(CONFLICT);
        if (body.establishedYear() > Year.now().getValue()) throw new ResponseStatusException(BAD_REQUEST);
        var hours = new ArrayList<OperationHours>();
        var seen = EnumSet.noneOf(Days.class);
        for (Hours h : body.operatingHours()) {
            if (!seen.add(h.days()) || (!h.isClosedToday() && (h.open() == null || h.close() == null
                    || java.time.Duration.between(h.open(), h.close()).toMinutes() < body.consultationDuration()))) throw new ResponseStatusException(BAD_REQUEST);
            var row = new OperationHours();
            row.setDays(h.days());
            row.setIsClosedToday(h.isClosedToday());
            row.setOpen(h.open() == null ? null : h.open().toString());
            row.setClose(h.close() == null ? null : h.close().toString());
            hours.add(row);
        }
        c.setClinicName(body.clinicName());
        c.setClinicType(body.clinicType());
        c.setClinicPhone(body.clinicPhone());
        c.setClinicEmail(body.clinicEmail());
        c.setEstablishedYear(Integer.toString(body.establishedYear()));
        c.setClinicAddress(body.clinicAddress());
        c.setClinicCity(body.clinicCity());
        c.setClinicState(body.clinicState());
        c.setClinicPincode(body.clinicPincode());
        c.setConsultationDuration(Integer.toString(body.consultationDuration()));
        c.getOperatingHours().clear();
        c.getOperatingHours().addAll(hours);
        schedule.rebuild(owner,14,true);
    }
}
