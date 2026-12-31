package com.harsh.AppointDoctor.Controllers;

import com.harsh.AppointDoctor.DTOs.ApiResponse;
import com.harsh.AppointDoctor.Services.ReviewManagement;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
public class ReviewController {
    private final ReviewManagement reviews;
    private static final String ROOT = "/appointment/doctor/reviews";
    public record Reply(String code) {}
    public record Report(String reason) {}
    public record Decision(String decision) {}

    private ResponseEntity<?> result(Object data) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.success(data, "OK", 200));
    }

    @GetMapping(ROOT)
    public ResponseEntity<?> dashboard(Authentication actor, @RequestParam(defaultValue="0") int page,
                                       @RequestParam(defaultValue="0") int stars) {
        return result(reviews.dashboard(actor, page, stars));
    }

    @PutMapping(ROOT + "/{id}/reply")
    public ResponseEntity<?> reply(Authentication actor, @PathVariable UUID id, @RequestBody Reply body) {
        return result(reviews.respond(actor, id, body.code()));
    }

    @PostMapping(ROOT + "/{id}/report")
    public ResponseEntity<?> report(Authentication actor, @PathVariable UUID id, @RequestBody Report body) {
        return result(reviews.report(actor, id, body.reason()));
    }

    @GetMapping("/api/public/doctors/{doctor}/reviews")
    public ResponseEntity<?> profile(@PathVariable String doctor, @RequestParam(defaultValue="0") int page) {
        return result(reviews.profile(doctor, page));
    }

    @GetMapping("/admin/review-reports")
    public ResponseEntity<?> reports(@RequestParam(defaultValue="0") int page) {
        return result(reviews.pending(page));
    }

    @PutMapping("/admin/review-reports/{id}")
    public ResponseEntity<?> moderate(Authentication actor, @PathVariable UUID id, @RequestBody Decision body) {
        reviews.decide(actor, id, body.decision());
        return result(null);
    }
}
