package com.harsh.AppointDoctor.Repo;

import com.harsh.AppointDoctor.Models.Specialist;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SpecialistRepo extends JpaRepository<Specialist,Integer> {
    java.util.Optional<Specialist> findBySpecialistIgnoreCase(String name);
    boolean existsBySpecialistIgnoreCaseAndIdNot(String name,Integer id);
    default Specialist requireActive(String name) {
        return java.util.Optional.ofNullable(name).map(String::strip).flatMap(this::findBySpecialistIgnoreCase)
            .filter(Specialist::isActive).orElseThrow(() -> new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST,"Choose an active specialization"));
    }
    List<Specialist> findByActiveTrueOrderBySpecialistAsc();
}
