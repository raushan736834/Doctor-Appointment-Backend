package com.harsh.AppointDoctor.Controllers;

import com.harsh.AppointDoctor.DTOs.ApiResponse;
import com.harsh.AppointDoctor.Models.*;
import com.harsh.AppointDoctor.Repo.SpecialistRepo;
import com.harsh.AppointDoctor.Services.RedisService;
import jakarta.persistence.EntityManager;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.security.Principal;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/admin/specializations")
@RequiredArgsConstructor
public class SpecializationController {
    private final SpecialistRepo repo;
    private final RedisService redis;
    private final EntityManager db;
    public record Edit(@NotBlank @Size(max=255) String specialist, @Size(max=255) String specialistOf,
                       @Size(max=255) String description, @Size(max=255) String image) {}
    public record State(@NotNull Boolean active) {}

    @GetMapping
    public ApiResponse<?> list(@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="") String q) {
        if(page<0 || page>1000000) throw new ResponseStatusException(BAD_REQUEST);
        var pageable=PageRequest.of(page,20,Sort.by("specialist","id"));
        var result=q.isBlank()?repo.findAll(pageable):repo.search(q.strip(),pageable);
        return ApiResponse.success(java.util.Map.of("content",result.getContent(),"pages",result.getTotalPages()),"Catalog",200);
    }

    @PostMapping @Transactional
    public ApiResponse<?> create(@Valid @RequestBody Edit edit, Principal actor) {
        return write(new Specialist(),edit,actor);
    }

    @PutMapping("/{id}") @Transactional
    public ApiResponse<?> edit(@PathVariable int id,@Valid @RequestBody Edit edit, Principal actor) {
        return write(find(id),edit,actor);
    }

    @PatchMapping("/{id}/status") @Transactional
    public ApiResponse<?> status(@PathVariable int id,@Valid @RequestBody State state,Principal actor) {
        var row=find(id);
        row.setActive(state.active());
        return save(row,actor,state.active()?"ACTIVATE":"DEACTIVATE");
    }

    private Specialist find(int id) {
        var row=db.find(Specialist.class,id,jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
        if(row==null)throw new ResponseStatusException(NOT_FOUND);
        return row;
    }

    private ApiResponse<?> write(Specialist row,Edit edit,Principal actor) {
        String name=edit.specialist().strip();
        if(repo.existsBySpecialistIgnoreCaseAndIdNot(name,row.getId()==null?-1:row.getId()))
            throw new ResponseStatusException(CONFLICT);
        row.setSpecialist(name);
        row.setDescription(edit.description());
        row.setImage(edit.image());
        row.setSpecialistOf(edit.specialistOf());
        return save(row,actor,row.getId()==null?"CREATE":"EDIT");
    }

    private ApiResponse<?> save(Specialist row,Principal actor,String action) {
        try {repo.saveAndFlush(row);}
        catch(org.springframework.dao.DataIntegrityViolationException duplicate){
            throw new ResponseStatusException(CONFLICT);
        }
        db.persist(new AdminEvent(actor.getName(),"SPECIALIZATION_"+action,row.getId().toString()));
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization(){
            @Override public void afterCommit(){redis.invalidateSpecialists();}
        });
        return ApiResponse.success(row,"Catalog updated",200);
    }
}
