package com.harsh.AppointDoctor.Repo;

import com.harsh.AppointDoctor.Models.Specialist;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SpecialistRepo extends JpaRepository<Specialist,Integer> {
    java.util.Optional<Specialist> findBySpecialistIgnoreCase(String name);
    boolean existsBySpecialistIgnoreCaseAndIdNot(String name,Integer id);
    @org.springframework.data.jpa.repository.Query("""
        select s from Specialist s where locate(lower(:q),lower(concat(s.specialist,' ',coalesce(s.specialistOf,''),' ',coalesce(s.description,''))))>0
        """)
    org.springframework.data.domain.Page<Specialist> search(@org.springframework.data.repository.query.Param("q") String q,org.springframework.data.domain.Pageable page);
    default Specialist requireActive(String name) {
        return java.util.Optional.ofNullable(name).map(String::strip).flatMap(this::findBySpecialistIgnoreCase)
            .filter(Specialist::isActive).orElseThrow(() -> new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST,"Choose an active specialization"));
    }
    List<Specialist> findByActiveTrueOrderBySpecialistAsc();
}
