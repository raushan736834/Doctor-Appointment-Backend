package com.harsh.AppointDoctor.Controllers;

import com.harsh.AppointDoctor.DTOs.ApiResponse;
import com.harsh.AppointDoctor.Enums.Role;
import com.harsh.AppointDoctor.Models.*;
import jakarta.persistence.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.security.Principal;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequiredArgsConstructor
public class PatientAccessController {
    private final EntityManager db;

    public record Change(@Email @NotBlank @Size(max=254) String email,
                         @NotNull com.harsh.AppointDoctor.Enums.UserAccountStatus status, @NotNull @PositiveOrZero Long version,
                         @NotBlank @Size(max=300) String reason) {}

    @PutMapping("/admin/patients/access")
    @Transactional
    public ApiResponse<?> change(@Valid @RequestBody Change input,Principal actor) {
        var patient=db.find(Users.class,input.email(),LockModeType.PESSIMISTIC_WRITE);
        if(patient==null) throw new ResponseStatusException(NOT_FOUND);
        if(actor.getName().equalsIgnoreCase(patient.getEmail()) ||
                patient.getRoles().size()!=1 || !patient.getRoles().contains(Role.USER))
            throw new ResponseStatusException(FORBIDDEN);
        if(patient.getSessionVersion()!=input.version() || patient.getUserStatus()==input.status())
            throw new ResponseStatusException(CONFLICT);
        patient.setUserStatus(input.status());
        patient.setSessionVersion(patient.getSessionVersion()+1);
        db.persist(new AdminEvent(actor.getName(),switch(input.status()){
            case ACTIVE -> "PATIENT_REACTIVATE";
            case SUSPENDED -> "PATIENT_SUSPEND";
            case BLOCKED -> "PATIENT_BLOCK";
        },
                patient.getEmail(),input.reason().strip()));
        return ApiResponse.success(patient.getSessionVersion(),"Patient access updated",200);
    }
}
