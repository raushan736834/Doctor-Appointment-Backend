package com.harsh.AppointDoctor.Controllers;

import com.harsh.AppointDoctor.DTOs.*;
import com.harsh.AppointDoctor.DTOs.DoctorDTOs.DoctorLoginResponse;
import com.harsh.AppointDoctor.Enums.AccountStatus;
import com.harsh.AppointDoctor.Enums.Role;
import com.harsh.AppointDoctor.Models.DoctorOnboarding.Doctor;
import com.harsh.AppointDoctor.Models.Users;
import com.harsh.AppointDoctor.Repo.DoctorOnboardingRepo.DoctorRepo;
import com.harsh.AppointDoctor.Repo.UserRepo;
import com.harsh.AppointDoctor.Services.JWTService;
import com.harsh.AppointDoctor.Services.MailService;
import com.harsh.AppointDoctor.Services.AuthService;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.annotation.*;
import static com.harsh.AppointDoctor.Utility.OtpGenerator.generateSixDigitOtp;

@RestController
@RequestMapping("/auth")
@RequiredArgsConstructor
@Slf4j
public class AuthController {

    private final AuthService service;
    private final JWTService jwtUtil;
    private final com.harsh.AppointDoctor.Services.AdminAccess access;
    private final com.harsh.AppointDoctor.Services.AdminFactor factor;
    private final MailService mailService;
    private final DoctorRepo doctorRepo;
    private final UserRepo userRepo;
    private final AuthenticationManager authManager;

    @GetMapping("/me")
    public ResponseEntity<ApiResponse<?>> getCurrentUser(HttpServletRequest request) {
        String refreshToken = null;

        // Extract refresh token from cookie
        if (request.getCookies() != null) {
            for (Cookie cookie : request.getCookies()) {
                if ("refreshToken".equals(cookie.getName())) {
                    refreshToken = cookie.getValue();
                    break;
                }
            }
        }

        if (refreshToken == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(ApiResponse.error("Refresh token not found",401));
        }

        try {
            // Validate refresh token
            if (!jwtUtil.validateRefreshToken(refreshToken)) {
                return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                        .body(ApiResponse.error( "Invalid or expired refresh token",401));
            }

            String email = jwtUtil.extractEmail(refreshToken);

            ApiResponse<?> userInfo = service.getCurrentUser(email,jwtUtil.sessionVersion(refreshToken),jwtUtil.hasFactor(refreshToken));
            return ResponseEntity.ok(userInfo);
        } catch (Exception e) {
            log.warn("Authentication request failed");
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(ApiResponse.error("Token validation failed",401));
        }
    }

    @PostMapping("/signup")
    public ResponseEntity<ApiResponse<?>> register(@jakarta.validation.Valid @RequestBody Users user) {
        checkNewPassword(user.getPassword());
        if (user.getRoles() != null && (user.getRoles().isEmpty() || user.getRoles().stream().anyMatch(java.util.Objects::isNull)))
            throw new IllegalArgumentException();
        try {
            boolean emailValidationResponse = service.userExistence(user.getEmail());
            if (emailValidationResponse) {
                return new ResponseEntity<>(ApiResponse.error("Email already in use",409), HttpStatus.CONFLICT);
            }
            // Add the user
            if (user.getRoles() != null && (user.getRoles().contains(Role.ADMIN) || user.getRoles().contains(Role.RECEPTIONIST))) {
                return ResponseEntity.status(403).body(ApiResponse.error("Access denied", 403));
            }
            user.setOtp(0);
            service.register(user);
            mailService.sendSimpleEmail(user.getEmail(), "Welcome to Appoint Doctor",
                    "Thank you for registering!");
            return new ResponseEntity<>(ApiResponse.success(null,"Account Created",200), HttpStatus.CREATED);
        } catch (Exception e) {
            log.warn("Authentication request failed");
            return new ResponseEntity<>(ApiResponse.error("Error occurred during creating account",500),
                    HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    @PostMapping("/login")
    public ResponseEntity<ApiResponse<?>> login(@jakarta.validation.Valid @RequestBody LoginRequest loginRequest, HttpServletResponse response) {
        try {
            Authentication authentication = authManager.authenticate(
                    new UsernamePasswordAuthenticationToken(loginRequest.getEmail(), loginRequest.getPassword())
            );

            if (authentication.isAuthenticated()) {
                String email = authentication.getName();
                long version=((com.harsh.AppointDoctor.Models.UserPrincipal)authentication.getPrincipal()).sessionVersion();
                boolean admin=authentication.getAuthorities().stream().anyMatch(a->"ROLE_ADMIN".equals(a.getAuthority()));
                if(admin){
                    if(access.scope(email)==com.harsh.AppointDoctor.Services.AdminAccess.Scope.NONE)
                        return ResponseEntity.status(403).body(ApiResponse.error("Administrator access is not assigned.",403));
                    if(loginRequest.getAdminCode()==null || loginRequest.getAdminCode().isBlank())
                        return ResponseEntity.status(401).body(ApiResponse.error("ADMIN_CODE_REQUIRED",401));
                    if(!factor.verify(email,loginRequest.getAdminCode()))
                        return ResponseEntity.status(401).body(ApiResponse.error("Invalid or expired authenticator code. Check your code or try later.",401));
                }
                String accessToken = jwtUtil.generateAccessToken(email,version,admin);
                String refreshToken = jwtUtil.generateRefreshToken(email,version,admin);
                Cookie refreshCookie = new Cookie("refreshToken", refreshToken);
                refreshCookie.setHttpOnly(true);
                refreshCookie.setSecure(true);
                refreshCookie.setPath("/");
                refreshCookie.setMaxAge(7 * 24 * 60 * 60); // 7 days
                refreshCookie.setAttribute("SameSite", "None");
                response.addCookie(refreshCookie);

                Users user = userRepo.findByEmail(email);
                DoctorLoginResponse doctorLoginResponse = null;
                if(user.getRoles().contains(Role.ADMIN)){
                    LoginResponse adminLoginResponse = new LoginResponse(
                            "Login successful",
                            accessToken,
                            loginRequest.getEmail(),
                            user.getRoles(),
                            user.getFirstName() + " " + user.getLastName()
                    );
                    return ResponseEntity.ok(ApiResponse.success(adminLoginResponse,"Login Successful",200));
                }
                if (user.getRoles().contains(Role.DOCTOR)) {
                    Doctor doctor = doctorRepo.findByEmail(loginRequest.getEmail());
                    if(doctor.getAccountStatus() == AccountStatus.COMPLETE){
                        doctorLoginResponse = new DoctorLoginResponse(
                                user.getFirstName() + " " + user.getLastName(),
                                loginRequest.getEmail(),
                                doctor.getDoctorId(),
                                accessToken,
                                user.getRoles(),
                                doctor.getAccountStatus(),
                                "Login successful",
                                doctor.getProfessional().getConsultationFees()
                        );
                    } else {
                        doctorLoginResponse = new DoctorLoginResponse(
                                user.getFirstName() + " " + user.getLastName(),
                                loginRequest.getEmail(),
                                doctor.getDoctorId(),
                                accessToken,
                                user.getRoles(),
                                doctor.getAccountStatus(),
                                "Login successful",
                                0
                        );
                    }
                    return ResponseEntity.ok(ApiResponse.success(doctorLoginResponse,"Login Successful",200));
                }
                LoginResponse userLoginResponse = null;
                userLoginResponse = new LoginResponse(
                        "Login successful",
                        accessToken,
                        loginRequest.getEmail(),
                        user.getRoles(),
                        user.getFirstName() + " " + user.getLastName()
                );
                userLoginResponse.setUserStatus(user.getUserStatus());
                return ResponseEntity.ok(ApiResponse.success(userLoginResponse,"Login Successful",200));
            }
            else {
                return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                        .body(ApiResponse.error("Invalid credentials",401));
            }
        } catch (AuthenticationException e) {
            log.warn("Sign-in rejected");
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(ApiResponse.error("Invalid credentials",401));
        }
    }


    @PostMapping("/forget")
    public ResponseEntity<ApiResponse<?>> forgetPassword(@jakarta.validation.Valid @RequestBody Users user){
        int otp = generateSixDigitOtp();
        if (service.issueOtp(user.getEmail(), otp)) {
            mailService.sendSimpleEmail(user.getEmail(), "Recover your account", "Your one-time code is " + otp);
        }
        return ResponseEntity.ok(ApiResponse.success(null, "Check your email for a code", 200));
    }

    @PostMapping("/forget/verify")
    public ResponseEntity<?> validateOTP(@jakarta.validation.Valid @RequestBody Users user, HttpServletResponse response) {
        Cookie grant = new Cookie("resetGrant", service.verifyOtp(user));
        grant.setHttpOnly(true);
        grant.setSecure(true);
        grant.setPath("/auth/reset");
        grant.setAttribute("SameSite", "Strict");
        grant.setMaxAge(300);
        response.addCookie(grant);
        return ResponseEntity.ok(ApiResponse.success(null, "Code verified", 200));
    }

    @PostMapping("/reset")
    public ResponseEntity<?> resetPassword(HttpServletRequest request,@jakarta.validation.Valid @RequestBody Users user,
            @CookieValue(value = "resetGrant", required = false) String grant) {
        checkNewPassword(user.getPassword());
        browserMutation(request);
        service.resetPassword(user, grant);
        return ResponseEntity.ok(ApiResponse.success(null, "Password updated", 200));
    }

    // Browser cross-origin requests with this header require a successful CORS preflight.
    private void browserMutation(HttpServletRequest request){
        if(!"XMLHttpRequest".equals(request.getHeader("X-Requested-With")))
            throw new org.springframework.security.access.AccessDeniedException("Browser header required");
    }

    @PostMapping("/logout-all")
    public ResponseEntity<ApiResponse<?>> logoutAll(java.security.Principal actor,HttpServletRequest request,HttpServletResponse response){
        browserMutation(request);
        service.logoutAll(actor.getName());
        return logout(request,response);
    }

    @PostMapping("/logout")
    public ResponseEntity<ApiResponse<?>> logout(HttpServletRequest request, HttpServletResponse response) {
        browserMutation(request);
        // Clear refresh token cookie
        try {
            Cookie refreshCookie = new Cookie("refreshToken", "");
            refreshCookie.setHttpOnly(true);
            refreshCookie.setSecure(true);
            refreshCookie.setPath("/");
            refreshCookie.setMaxAge(0); // Delete cookie
            refreshCookie.setAttribute("SameSite", "None");
            response.addCookie(refreshCookie);

            // Invalidate refresh token from server side
            if (request.getCookies() != null) {
                for (Cookie cookie : request.getCookies()) {
                    if ("refreshToken".equals(cookie.getName()) && !cookie.getValue().isEmpty()) {
                        jwtUtil.invalidateRefreshToken(cookie.getValue());
                        break;
                    }
                }
            }

            return ResponseEntity.ok(ApiResponse.success( null,"Logged out successfully",200));
        } catch (Exception e) {
            throw new RuntimeException("Error during logout");
        }
    }

    @PostMapping("/refresh-token")
    public ResponseEntity<ApiResponse<?>> refresh(HttpServletRequest request, HttpServletResponse response) {
        browserMutation(request);
        String refreshToken = null;

        // Extract refresh token from cookie
        if (request.getCookies() != null) {
            for (Cookie cookie : request.getCookies()) {
                if ("refreshToken".equals(cookie.getName())) {
                    refreshToken = cookie.getValue();
                    break;
                }
            }
        }

        if (refreshToken == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(ApiResponse.error( "Refresh token not found",401));
        }

        try {
            // Validate refresh token
            if (!jwtUtil.consumeRefreshToken(refreshToken)) {
                return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                        .body(ApiResponse.error( "Invalid or expired refresh token",401));
            }

            String email = jwtUtil.extractEmail(refreshToken);

            long version=jwtUtil.sessionVersion(refreshToken);
            String newAccessToken = jwtUtil.generateAccessToken(email,version,jwtUtil.hasFactor(refreshToken));

            // Optionally generate new refresh token (token rotation)
            String newRefreshToken = jwtUtil.generateRefreshToken(email,version,jwtUtil.hasFactor(refreshToken));



            // Set new refresh token cookie
            Cookie newRefreshCookie = new Cookie("refreshToken", newRefreshToken);
            newRefreshCookie.setHttpOnly(true);
            newRefreshCookie.setSecure(true); // Set to true in production
            newRefreshCookie.setPath("/");
            newRefreshCookie.setMaxAge(7 * 24 * 60 * 60); // 7 days
            newRefreshCookie.setAttribute("SameSite", "None");
            response.addCookie(newRefreshCookie);

            return ResponseEntity.ok(ApiResponse.success(newAccessToken, "Token refreshed successfully",200));

        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(ApiResponse.error( "Token refresh failed",401));
        }
    }

    private static void checkNewPassword(String password) {
        if (password == null || password.isBlank() || password.length() < 8 ||
                password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72)
            throw new IllegalArgumentException();
    }

    @PutMapping("/change-password")
    public ResponseEntity<ApiResponse<?>> changePassword(
            @jakarta.validation.Valid @RequestBody ChangePasswordRequest request,
            org.springframework.security.core.Authentication authentication) {
        String email = authentication.getName();
        checkNewPassword(request.getNewPassword());
        try {
            service.changePassword(email, request.getOldPassword(), request.getNewPassword());
            return ResponseEntity.ok(ApiResponse.success(null,"Password changed successfully",200));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(ApiResponse.error("Request could not be completed",400));
        } catch (Exception e){
            throw new RuntimeException(e.getMessage());
        }
    }
}