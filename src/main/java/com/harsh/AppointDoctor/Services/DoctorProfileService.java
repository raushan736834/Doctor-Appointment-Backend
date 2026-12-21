package com.harsh.AppointDoctor.Services;

import com.harsh.AppointDoctor.DTOs.DoctorDTOs.OperatingHoursResponse;
import com.harsh.AppointDoctor.Models.DoctorOnboarding.Doctor;
import com.harsh.AppointDoctor.Models.DoctorProfile;
import com.harsh.AppointDoctor.Models.Qualification;
import com.harsh.AppointDoctor.Models.Specialist;
import com.harsh.AppointDoctor.Repo.DoctorOnboardingRepo.DoctorRepo;
import com.harsh.AppointDoctor.Repo.DoctorProfileRepo;
import com.harsh.AppointDoctor.Repo.SpecialistRepo;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

@RequiredArgsConstructor
@Service
public class DoctorProfileService {


    private final DoctorProfileRepo doctorRepository;
    private final DoctorRepo doctorRepo;
    private final SpecialistRepo specialistRepo;

    public DoctorProfile saveDoctor(DoctorProfile doctor) {
        doctor.setCatalogEntry(specialistRepo.requireActive(doctor.getSpecialization()));
        for (Qualification q : doctor.getQualifications()) {
            q.setDoctor(doctor);
        }
        return doctorRepository.save(doctor);
    }

    public List<DoctorProfile> getAllDoctors() {
        return doctorRepository.findAll();
    }

    public List<DoctorProfile> saveAllDoctors(List<DoctorProfile> doctors) {
        for (DoctorProfile doctor : doctors) {
            doctor.setCatalogEntry(specialistRepo.requireActive(doctor.getSpecialization()));
            doctor.getQualifications().forEach(q -> q.setDoctor(doctor)); // link back
        }
        return doctorRepository.saveAll(doctors);
    }

    public List<DoctorProfile> searchDoctors(String keyword) {
        return doctorRepository.searchDoctor(keyword);
    }

    public List<Doctor> searchDoctorDetails(String keyword) {
        return doctorRepo.searchDoctorDetails(keyword).stream().filter(d -> d.getAccountStatus() == com.harsh.AppointDoctor.Enums.AccountStatus.COMPLETE).toList();
    }

    public DoctorProfile getDoctorBySpecializationAndId(DoctorProfile doctor) {
        return doctorRepository.findBySpecializationAndIdIgnoreCase(doctor.getSpecialization(),doctor.getId());
    }

    public Doctor getDoctorById(String doctorId) {
        Doctor d = doctorRepo.findByDoctorIdIgnoreCase(doctorId);
        return d != null && d.getAccountStatus() == com.harsh.AppointDoctor.Enums.AccountStatus.COMPLETE ? d : null;
    }

    public List<String> getAllSpecialization() {
        return doctorRepository.findSpecialization();
    }

    public DoctorProfile getDoctorData(String email) {
        return doctorRepository.findByEmail(email);
    }

    private final RedisService redisService;

    public List<Specialist> saveAllSpecialist(List<Specialist> specialists) {
        var saved = specialistRepo.saveAll(specialists);
        redisService.invalidateSpecialists();
        return saved;
    }

    public List<String> getDistinctCities() {
        return doctorRepository.findDistinctCities();
    }

    public List<DoctorProfile> searchDoctorsByCityAndSpecialist(String city, String specialist) {
        return doctorRepository.findBySpecializationAndCityIgnoreCase(specialist,city);
    }

    public List<OperatingHoursResponse> getOperatingHours(String doctorId) {
        return doctorRepository.findOperatingHoursByDoctorId(doctorId);
    }
}

