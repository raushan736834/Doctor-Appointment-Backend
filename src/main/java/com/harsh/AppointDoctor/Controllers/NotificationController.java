package com.harsh.AppointDoctor.Controllers;

import com.harsh.AppointDoctor.DTOs.ApiResponse;
import com.harsh.AppointDoctor.Models.Notification;
import com.harsh.AppointDoctor.Services.NotificationService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/notifications")
@RequiredArgsConstructor
public class NotificationController {

    private final NotificationService notificationService;

    private final com.harsh.AppointDoctor.Services.NotificationPreferences preferences;

    @GetMapping
    public ApiResponse<?> page(java.security.Principal user, @RequestParam(required=false) Long before,
                               @RequestParam(defaultValue="20") int size) {
        return ApiResponse.success(notificationService.inbox(user.getName(),before,size),"Inbox",200);
    }

    @GetMapping("/preferences")
    public ApiResponse<?> preferences(java.security.Principal user) {
        return ApiResponse.success(preferences.read(user.getName()),"Preferences",200);
    }

    @PutMapping("/preferences")
    public ApiResponse<?> save(java.security.Principal user,
        @jakarta.validation.Valid @RequestBody com.harsh.AppointDoctor.Services.NotificationPreferences.Update update) {
        return ApiResponse.success(preferences.save(user.getName(),update),"Saved",200);
    }

    // Bounded compatibility endpoint for older clients.
    @GetMapping("/user/{userEmail}")
    public ResponseEntity<ApiResponse<List<Notification>>> getUserNotifications(@PathVariable String userEmail) {
        com.harsh.AppointDoctor.Utility.CurrentPatient.requireOwner(userEmail);
        List<Notification> notifications = notificationService.inbox(userEmail,null,20).items();
        return ResponseEntity.ok(ApiResponse.success(notifications,"",200));
    }

    @GetMapping("/user/{userEmail}/unread-count")
    public ResponseEntity<ApiResponse<Long>> getUnreadCount(@PathVariable String userEmail) {
        com.harsh.AppointDoctor.Utility.CurrentPatient.requireOwner(userEmail);
        long count = notificationService.getUnreadCount(userEmail);
        return ResponseEntity.ok(ApiResponse.success(count,"",200));
    }

    @PutMapping("/{notificationId}/read")
    public ResponseEntity<?> markAsRead(@PathVariable Long notificationId) {
        notificationService.markAsRead(notificationId);
        return ResponseEntity.ok().build();
    }

    @PutMapping("/user/{userEmail}/mark-all-read")
    public ResponseEntity<?> markAllAsRead(@PathVariable String userEmail) {
        com.harsh.AppointDoctor.Utility.CurrentPatient.requireOwner(userEmail);
        notificationService.markAllAsRead(userEmail);
        return ResponseEntity.ok().build();
    }


}
