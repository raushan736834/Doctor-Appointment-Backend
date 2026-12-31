package com.harsh.AppointDoctor.Services;

import com.harsh.AppointDoctor.DTOs.DoctorDTOs.DoctorReviewResponseDTO;
import com.harsh.AppointDoctor.DTOs.DoctorDTOs.RatingRequestDTO;
import com.harsh.AppointDoctor.Enums.AppointmentStatus;
import com.harsh.AppointDoctor.Models.AppointmentBooking;
import com.harsh.AppointDoctor.Models.DoctorOnboarding.Doctor;
import com.harsh.AppointDoctor.Models.DoctorOnboarding.DoctorRating;
import com.harsh.AppointDoctor.Models.Users;
import com.harsh.AppointDoctor.Repo.AppointmentBookingRepo;
import com.harsh.AppointDoctor.Repo.DoctorOnboardingRepo.DoctorRatingRepo;
import com.harsh.AppointDoctor.Repo.DoctorOnboardingRepo.DoctorRepo;
import com.harsh.AppointDoctor.Repo.UserRepo;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
public class DoctorRatingService {

    private final AppointmentBookingRepo appointmentRepo;
    private final DoctorRatingRepo ratingRepo;
    private final DoctorRepo doctorRepo;
    private final UserRepo userRepo;
    private final java.time.Clock clock;

    @Transactional(isolation = org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public void submitRating(RatingRequestDTO dto, String userEmail) {
        AppointmentBooking appointment =
                appointmentRepo.lockById(dto.getAppointmentId())
                        .orElseThrow(() -> new IllegalArgumentException("Appointment not found"));

        if (!appointment.getEmail().equals(userEmail)) {
            throw new AccessDeniedException("This appointment does not belong to you");
        }

        if (appointment.getStatus() != AppointmentStatus.COMPLETED) {
            throw new IllegalStateException("Appointment not completed yet");
        }

        Doctor doctor = doctorRepo.lockReview(appointment.getSlot().getDoctor().getDoctorId()).orElseThrow();
        Users user = userRepo.findByEmail(userEmail);
        if (doctor.getEmail().equals(userEmail)) {
            throw new IllegalStateException("Doctors cannot rate themselves");
        }

        if (ratingRepo.existsByAppointment(appointment)) {
            throw new IllegalStateException("Rating already submitted");
        }

        DoctorRating rating = new DoctorRating();
        rating.setDoctor(doctor);
        rating.setUser(user);
        rating.setAppointment(appointment);
        rating.setRating(dto.getRating());
        rating.setReview(dto.getReview());
        rating.setAnonymous(dto.isAnonymous());
        rating.setPublishComment(dto.isPublishComment());
        rating.setCreatedAt(LocalDateTime.now(clock));

        ratingRepo.saveAndFlush(rating);
        Object[] stats = ratingRepo.totals(doctor).getFirst();
        doctor.setTotalRatings(Math.toIntExact((Long) stats[1]));
        doctor.setAverageRating(Math.round((Double) stats[0] * 10.0) / 10.0);
    }

    @Transactional(readOnly = true)
    public List<DoctorReviewResponseDTO> getDoctorReviews(String doctorId) {

        return ratingRepo
                .findByDoctor_DoctorIdOrderByCreatedAtDesc(doctorId)
                .stream()
                .map(r -> new DoctorReviewResponseDTO(
                        r.isAnonymous()
                                ? "Anonymous"
                                : "Verified patient",
                        r.getRating(),
                        ReviewManagement.visibleText(r),
                        r.getCreatedAt(),
                        ReviewManagement.reply(r)
                ))
                .toList();
    }
}

