package com.harsh.AppointDoctor.Services;

import com.harsh.AppointDoctor.Repo.DoctorOnboardingRepo.DoctorRepo;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class SlotGenerationService {
    private final DoctorRepo doctors;
    private final ClinicSchedule schedule;
    public void generateSlotsForDoctor(String id,int days){
        schedule.generate(id,days);
    }
    public void generateSlotsForAllDoctors(){
        for(var doctor:doctors.findAll()) schedule.generate(doctor.getDoctorId(),14);
    }
}
