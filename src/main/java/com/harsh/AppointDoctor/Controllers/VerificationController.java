package com.harsh.AppointDoctor.Controllers;

import com.harsh.AppointDoctor.DTOs.ApiResponse;
import com.harsh.AppointDoctor.Enums.AccountStatus;
import com.harsh.AppointDoctor.Models.DoctorOnboarding.Doctor;
import com.harsh.AppointDoctor.Repo.DoctorOnboardingRepo.DoctorRepo;
import com.harsh.AppointDoctor.Services.DoctorOnboardingService.DoctorService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.security.Principal;
import java.util.Map;
import static org.springframework.http.HttpStatus.*;
import static com.harsh.AppointDoctor.Enums.AccountStatus.*;

@RestController
@RequiredArgsConstructor
public class VerificationController {
    private final DoctorRepo doctors;
    private final jakarta.persistence.EntityManager entityManager;
    private final DoctorService profiles;
    public enum Decision { APPROVE, REJECT }
    public record Review(@NotNull Decision decision, @NotBlank String reviewId, @Size(max=1000) String reason) {}
    public record Status(AccountStatus status, String reason, Long submittedAt) {}

    @GetMapping("/admin/verifications")
    public ApiResponse<?> list(@RequestParam(defaultValue="PENDING") AccountStatus status,
                               @RequestParam(defaultValue="0") int page) {
        if (page < 0 || page > 1000000 || (status!=PENDING && status!=COMPLETE && status!=REJECTED))
            throw new ResponseStatusException(BAD_REQUEST);
        var rows = doctors.findByAccountStatusOrderBySubmittedAtAscDoctorIdAsc(status, PageRequest.of(page,20));
        return ApiResponse.success(Map.of("content",rows.getContent(),"pages",rows.getTotalPages(),
                "total",rows.getTotalElements()),"Applications",200);
    }

    @GetMapping("/admin/verifications/{id}")
    @Transactional(readOnly=true)
    public ApiResponse<?> detail(@PathVariable String id) {
        Doctor d = doctors.findById(id).orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
        if (d.getAccountStatus()!=PENDING && d.getAccountStatus()!=COMPLETE && d.getAccountStatus()!=REJECTED)
            throw new ResponseStatusException(NOT_FOUND);
        var profile = profiles.getDoctorDetails(d.getEmail()).getBody().getData();
        return ApiResponse.success(new Detail(profile,d.getAccountStatus(),d.getReviewId(),d.getRejectionReason(),
                d.getReviewedBy(),d.getReviewedAt()),"Application",200);
    }
    public record Detail(com.harsh.AppointDoctor.DTOs.DoctorDTOs.DoctorDTO profile, AccountStatus status,
                         String reviewId, String reason, String reviewedBy, Long reviewedAt) {}

    @PutMapping("/admin/verifications/{id}")
    @Transactional
    public ApiResponse<?> decide(@PathVariable String id, @Valid @RequestBody Review review, Principal actor) {
        Doctor d = doctors.lockReview(id).orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
        if (actor.getName().equalsIgnoreCase(d.getEmail())) throw new ResponseStatusException(FORBIDDEN);
        if (d.getAccountStatus()!=PENDING || !review.reviewId().equals(d.getReviewId()))
            throw new ResponseStatusException(CONFLICT);
        if (review.decision()==Decision.REJECT) {
            if (review.reason()==null || review.reason().isBlank()) throw new ResponseStatusException(BAD_REQUEST);
            d.setRejectionReason(review.reason().strip());
            d.setAccountStatus(REJECTED);
        } else {
            if (d.getProfessional()==null || d.getClinicInfos()==null || d.getDoctorEducation().isEmpty()
                    || !DoctorService.hasRequiredDocuments(d))
                throw new ResponseStatusException(UNPROCESSABLE_ENTITY);
            d.setRejectionReason(null);
            d.setAccountStatus(COMPLETE);
        }
        d.setReviewedBy(actor.getName());
        d.setReviewedAt(System.currentTimeMillis());
        entityManager.persist(new com.harsh.AppointDoctor.Models.AdminEvent(actor.getName(), "DOCTOR_" + review.decision(), id));
        return ApiResponse.success(d.getAccountStatus(),"Decision saved",200);
    }

    @GetMapping("/api/doctors/verification")
    public ApiResponse<?> status(Principal actor) {
        Doctor d = doctors.findByEmail(actor.getName());
        if (d==null) throw new ResponseStatusException(NOT_FOUND);
        return ApiResponse.success(new Status(d.getAccountStatus(),d.getRejectionReason(),d.getSubmittedAt()),"Status",200);
    }

    @PostMapping("/api/doctors/revise")
    @Transactional
    public ApiResponse<?> revise(Principal actor) {
        Doctor d = doctors.lockProfile(actor.getName()).orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
        if (d.getAccountStatus()!=REJECTED) throw new ResponseStatusException(CONFLICT);
        d.setAccountStatus(PERSONAL);
        return ApiResponse.success(PERSONAL,"Editing reopened",200);
    }
}
