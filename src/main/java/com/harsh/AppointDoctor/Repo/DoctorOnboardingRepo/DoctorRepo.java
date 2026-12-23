package com.harsh.AppointDoctor.Repo.DoctorOnboardingRepo;

import com.harsh.AppointDoctor.Models.DoctorOnboarding.Doctor;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface DoctorRepo extends JpaRepository<Doctor, String> {
    interface ReviewRow {String getDoctorId(); String getFirstName(); String getLastName(); Long getSubmittedAt();}
    @Query("""
      select d.doctorId as doctorId,d.firstName as firstName,d.lastName as lastName,d.submittedAt as submittedAt
      from Doctor d where d.accountStatus=:status and (:q='' or
      locate(lower(:q),lower(concat(coalesce(d.firstName,''),' ',coalesce(d.lastName,''),' ',d.doctorId)))>0)
      order by d.submittedAt,d.doctorId
      """)
    org.springframework.data.domain.Page<ReviewRow> reviewPage(@Param("status") com.harsh.AppointDoctor.Enums.AccountStatus status,
        @Param("q") String q, org.springframework.data.domain.Pageable page);
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from Doctor d where d.doctorId = :id")
    Optional<Doctor> lockReview(@Param("id") String id);
    Doctor findByEmail(String email);
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from Doctor d where d.email = :email")
    Optional<Doctor> lockProfile(@Param("email") String email);

    @Query("SELECT d FROM Doctor d LEFT JOIN FETCH d.documents WHERE d.email = :email")
    Optional<Doctor> findByEmailWithDocuments(@Param("email") String email);

    @Query("""
    SELECT DISTINCT d FROM Doctor d 
    LEFT JOIN d.clinicInfos c 
    LEFT JOIN d.professional p
    LEFT JOIN p.catalogEntry spec
    WHERE spec.active = true AND (LOWER(CONCAT(d.firstName, ' ', d.lastName)) LIKE LOWER(CONCAT('%', :keyword, '%'))
       OR LOWER(spec.specialist) LIKE LOWER(CONCAT('%', :keyword, '%'))
       OR LOWER(c.clinicName) LIKE LOWER(CONCAT('%', :keyword, '%'))
       OR LOWER(c.clinicCity) LIKE LOWER(CONCAT('%', :keyword, '%')))
    """)
    List<Doctor> searchDoctorDetails(@Param("keyword") String keyword);

    Doctor findByDoctorIdIgnoreCase(String id);

}
