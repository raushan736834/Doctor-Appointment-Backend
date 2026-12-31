package com.harsh.AppointDoctor.Repo.DoctorOnboardingRepo;

import com.harsh.AppointDoctor.Models.AppointmentBooking;
import com.harsh.AppointDoctor.Models.DoctorOnboarding.DoctorRating;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface DoctorRatingRepo extends JpaRepository<DoctorRating, UUID> {

    @org.springframework.data.jpa.repository.Query("select avg(r.rating),count(r) from DoctorRating r where r.doctor=:doctor and r.rating between 1 and 5")
    List<Object[]> totals(com.harsh.AppointDoctor.Models.DoctorOnboarding.Doctor doctor);

    boolean existsByAppointment(AppointmentBooking appointment);

    List<DoctorRating> findByDoctor_DoctorIdOrderByCreatedAtDesc(String doctorId);
}

