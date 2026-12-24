package com.harsh.AppointDoctor.Repo;

import com.harsh.AppointDoctor.DTOs.DoctorDTOs.DoctorAppointmentResponseDTO;
import com.harsh.AppointDoctor.DTOs.UserAppointmentResponse;
import com.harsh.AppointDoctor.Enums.AppointmentStatus;
import com.harsh.AppointDoctor.Models.AppointmentBooking;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@Repository
public interface AppointmentBookingRepo
        extends JpaRepository<AppointmentBooking, UUID> {
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select item from AppointmentBooking item where item.appointmentId = :id")
    java.util.Optional<AppointmentBooking> lockById(UUID id);

    @Query("""
        select b.appointmentId from AppointmentBooking b join b.payment p
        where b.status=com.harsh.AppointDoctor.Enums.AppointmentStatus.CANCEL_PENDING
        or p.refundStatus=com.harsh.AppointDoctor.Enums.RefundStatus.QUEUED
        """)
    List<UUID> pendingRefundIds();
    @Query("select b.appointmentId from AppointmentBooking b join b.payment p where b.status='CANCEL_PENDING' and p.refundStatus in ('INITIATED','COMPLETED') order by b.appointmentId")
    List<UUID> readyCancellations(Pageable page);


    @Query(value = """
    SELECT new com.harsh.AppointDoctor.DTOs.UserAppointmentResponse(
        b.appointmentId,
        CONCAT(d.firstName, ' ', d.lastName),
        spec.specialist,
        s.slotDate,
        s.slotTime,
        p.consultationFees,
        p.yearOfExp, p.practiceStartDate,
        c.clinicAddress,
        c.clinicName,
        b.status,
        b.selectedPayment,
        d.doctorId,
        r.rating,
        r.review,
        r.anonymous
    )
    FROM AppointmentBooking b
    JOIN b.slot s
    JOIN s.doctor d
    LEFT JOIN d.professional p
    LEFT JOIN p.catalogEntry spec
    LEFT JOIN d.clinicInfos c
    LEFT JOIN DoctorRating r ON r.appointment = b
    WHERE b.email = :email
      AND b.status IN :statuses
      AND (:active = false OR s.slotDate > :today OR (s.slotDate = :today AND s.slotTime >= :now))
      AND (:past = false OR s.slotDate < :today)
    """, countQuery = """
    SELECT count(b) FROM AppointmentBooking b JOIN b.slot s
    WHERE b.email = :email
      AND b.status IN :statuses
      AND (:active = false OR s.slotDate > :today OR (s.slotDate = :today AND s.slotTime >= :now))
      AND (:past = false OR s.slotDate < :today)
    """)
    Page<UserAppointmentResponse> listForPatient(
            String email, List<AppointmentStatus> statuses, boolean active, boolean past,
            LocalDate today, java.time.LocalTime now, Pageable pageable);

    /* ---------------- BASIC ---------------- */

    java.util.Optional<AppointmentBooking> findByAppointmentIdAndEmail(UUID appointmentId, String email);

    java.util.Optional<AppointmentBooking> findByRequestKey(String requestKey);







    /* -------- COUNT BOOKINGS FOR A DOCTOR -------- */

    long countBySlot_Doctor_DoctorId(String doctorId);

    /* -------- BOOKINGS FOR A DOCTOR ON A DATE -------- */

    List<AppointmentBooking>
    findBySlot_Doctor_DoctorIdAndSlot_SlotDateAndStatusIn(
            String doctorId,
            LocalDate slotDate,
            List<AppointmentStatus> status
    );

    @Query("""
    SELECT new com.harsh.AppointDoctor.DTOs.DoctorDTOs.DoctorAppointmentResponseDTO(
        b.appointmentId,
        b.fullName,
        b.patientEmail,
        b.phone,
        s.slotDate,
        s.slotTime,
        b.status,
        b.selectedPayment,
        p.consultationFees
    )
    FROM AppointmentBooking b
    JOIN b.slot s
    JOIN s.doctor d
    JOIN d.professional p
    WHERE d.doctorId = :doctorId
      AND s.slotDate BETWEEN :startDate AND :endDate
      AND b.status IN :statuses
""")
    Page<DoctorAppointmentResponseDTO> findDoctorAppointmentsBetweenDates(
            @Param("doctorId") String doctorId,
            @Param("startDate") LocalDate startDate,
            @Param("endDate") LocalDate endDate,
            @Param("statuses") List<AppointmentStatus> statuses,
            Pageable pageable
    );





    boolean existsBySlot_SlotIdAndEmailAndStatusIn(String slotId, String email, java.util.Collection<AppointmentStatus> statuses);
}
