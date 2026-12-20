package com.harsh.AppointDoctor.Services;

import com.harsh.AppointDoctor.DTOs.DoctorDTOs.ProfileEdits.*;
import com.harsh.AppointDoctor.Enums.AccountStatus;
import com.harsh.AppointDoctor.Enums.Days;
import com.harsh.AppointDoctor.Models.DoctorOnboarding.*;
import com.harsh.AppointDoctor.Repo.DoctorOnboardingRepo.DoctorRepo;
import com.harsh.AppointDoctor.Repo.UserRepo;
import java.time.Year;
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

    public void professional(String email, Professional body) {
        var p = profile(email).getProfessional();
        if (p == null) throw new ResponseStatusException(CONFLICT);
        p.setYearOfExp(body.yearOfExp());
        p.setSpecialization(body.specialization());
        p.setSubSpeciality(body.subSpeciality());
        p.setConsultationFees(body.consultationFees());
        p.setCurrentHospital(body.currentHospital());
        p.setMedicalCouncil(body.medicalCouncil());
        p.setLanguageKnown(body.languageKnown());
    }

    public void education(String email, Education body) {
        Doctor doctor = profile(email);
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
        var c = profile(email).getClinicInfos();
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
    }
}
