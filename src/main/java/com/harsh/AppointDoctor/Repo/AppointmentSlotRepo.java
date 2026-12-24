package com.harsh.AppointDoctor.Repo;

import com.harsh.AppointDoctor.Models.AppointmentSlot;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

public interface AppointmentSlotRepo extends JpaRepository<AppointmentSlot, String> {
    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = "doctor")
    java.util.Optional<AppointmentSlot> findById(String id);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select item from AppointmentSlot item where item.slotId = :id")
    java.util.Optional<AppointmentSlot> lockById(String id);

    @Query("""
        SELECT s FROM AppointmentSlot s
        WHERE s.doctor.doctorId = :doctorId
          AND s.slotDate = :date
          AND s.status = 'AVAILABLE' AND s.closedBySchedule=false AND s.atCapacity=false
          AND s.doctor.accountStatus = COMPLETE
          AND (
                :date > :today
                OR (:date = :today AND s.slotTime > :now)
              )
    """)
    List<AppointmentSlot> findAvailableSlots(
            @Param("doctorId") String doctorId,
            @Param("date") LocalDate date,
            @Param("today") LocalDate today,
            @Param("now") LocalTime now
    );



    boolean existsByDoctor_DoctorIdAndSlotDateAndSlotTime(
            String doctorId,
            LocalDate slotDate,
            LocalTime slotTime
    );
}
