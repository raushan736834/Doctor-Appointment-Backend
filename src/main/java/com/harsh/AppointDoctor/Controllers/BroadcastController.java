package com.harsh.AppointDoctor.Controllers;

import com.harsh.AppointDoctor.DTOs.ApiResponse;
import com.harsh.AppointDoctor.Models.Broadcast.Audience;
import com.harsh.AppointDoctor.Services.BroadcastService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.security.Principal;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/admin/broadcasts")
@RequiredArgsConstructor
public class BroadcastController {
    private final BroadcastService service;
    public record Draft(@NotNull Audience audience,@NotBlank @Size(max=120) String title,
                        @NotBlank @Size(max=1000) String message){}

    @PostMapping("/preview")
    public ApiResponse<?> preview(@Valid @RequestBody Draft draft,Principal actor){
        return ApiResponse.success(service.preview(actor.getName(),draft.audience(),draft.title(),draft.message()),"Preview",200);
    }
    @PostMapping("/{id}/confirm")
    public ApiResponse<?> send(@PathVariable UUID id,Principal actor){
        return ApiResponse.success(service.confirm(actor.getName(),id.toString()),"Broadcast accepted",200);
    }
    @DeleteMapping("/{id}")
    public ApiResponse<?> discard(@PathVariable UUID id,Principal actor){
        service.discard(actor.getName(),id.toString());
        return ApiResponse.success(null,"Preview discarded",200);
    }
    @GetMapping
    public ApiResponse<?> history(){return ApiResponse.success(service.history(),"Recent broadcasts",200);}
}
