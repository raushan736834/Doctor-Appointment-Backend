package com.harsh.AppointDoctor.Controllers;

import com.harsh.AppointDoctor.DTOs.ApiResponse;
import com.harsh.AppointDoctor.Models.UsersProfile;
import com.harsh.AppointDoctor.Services.UserProfileService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/user")
public class UserProfileController {
    @Autowired
    private UserProfileService userProfileService;


    @PutMapping("update-profile")
    public ResponseEntity<ApiResponse<?>> updateProfile(@RequestBody UsersProfile profile) {
        com.harsh.AppointDoctor.Utility.CurrentPatient.requireOwner(profile.getEmail());
        try {
            ResponseEntity<?> emailValidationResponse = userProfileService.userExistence(profile.getEmail());

            if (emailValidationResponse.getStatusCode() == HttpStatus.NOT_FOUND) {
                return new ResponseEntity<>(ApiResponse.error("User not found",404), HttpStatus.NOT_FOUND);
            }
            return userProfileService.updateUserProfile(profile);
        } catch (Exception e) {
            return new ResponseEntity<>(ApiResponse.error("Error updating profile", 500), HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    @GetMapping("/{email}")
    public ResponseEntity<ApiResponse<?>> getUser(@PathVariable String email){
        com.harsh.AppointDoctor.Utility.CurrentPatient.requireOwner(email);
        return userProfileService.getUserById(email);
    }
}

