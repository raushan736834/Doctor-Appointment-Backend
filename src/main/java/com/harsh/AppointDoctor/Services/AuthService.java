package com.harsh.AppointDoctor.Services;

import com.harsh.AppointDoctor.DTOs.ApiResponse;
import com.harsh.AppointDoctor.DTOs.DoctorDTOs.DoctorInfoResponse;
import com.harsh.AppointDoctor.DTOs.UserInfoResponse;
import com.harsh.AppointDoctor.Enums.AccountStatus;
import com.harsh.AppointDoctor.Enums.Role;
import com.harsh.AppointDoctor.Models.DoctorOnboarding.Doctor;
import com.harsh.AppointDoctor.Models.DoctorProfile;
import com.harsh.AppointDoctor.Models.Users;
import com.harsh.AppointDoctor.Models.UsersProfile;
import com.harsh.AppointDoctor.Repo.DoctorOnboardingRepo.DoctorRepo;
import com.harsh.AppointDoctor.Repo.DoctorProfileRepo;
import com.harsh.AppointDoctor.Repo.UserProfileRepo;
import com.harsh.AppointDoctor.Repo.UserRepo;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.UUID;

@Service
public class AuthService {
    @jakarta.persistence.PersistenceContext private jakarta.persistence.EntityManager db;

    @Autowired
    private UserRepo repo;

    @Autowired
    private UserProfileRepo profileRepo;

    @Autowired
    DoctorProfileRepo doctorProfileRepo;

    @Autowired
    private DoctorRepo doctorRepo;

    @Autowired
    private JWTService jwtService;

    @Autowired
    AuthenticationManager authenticationManager;

    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(12);

    public ApiResponse<?> getCurrentUser(String email,long version,boolean mfa) {
        Users user = repo.findByEmail(email);
        if (user == null) throw new RuntimeException("User Not Found");

        String fullName = user.getFirstName() + " " + user.getLastName();
        String accessToken = jwtService.generateAccessToken(email,version,mfa); // Generate token

        if (user.getRoles().contains(Role.DOCTOR)) {
            Doctor doctor = doctorRepo.findByEmail(email);
            if (doctor != null) {
                String doctorId = doctor.getDoctorId();
                String accountStatus = doctor.getAccountStatus().name();
                int consultationFees = doctor.getProfessional() == null ? 0 : doctor.getProfessional().getConsultationFees();
                DoctorInfoResponse doctorInfoResponse = new DoctorInfoResponse(
                        user.getEmail(),
                        fullName,
                        user.getRoles(),
                        doctorId,
                        accountStatus,
                        accessToken,
                        consultationFees
                );
                return ApiResponse.success(doctorInfoResponse,"Data Fetched",200);
            }
        }

        UserInfoResponse userInfoResponse =  new UserInfoResponse(
                user.getEmail(),
                fullName,
                user.getRoles(),
                accessToken, user.getUserStatus()
        );
        return ApiResponse.success(userInfoResponse,"Data Fetched",200);
    }


    @Transactional
    public void register(Users user) {
        if (user.getRoles()!=null && user.getRoles().stream().anyMatch(r -> r!=Role.USER && r!=Role.DOCTOR)) throw new IllegalArgumentException();
        user.setPassword(encoder.encode(user.getPassword()));
        if (user.getRoles() == null) {
            user.setRoles(List.of(Role.USER));
        } else {
            // Convert each role to uppercase before assigning
            List<Role> uppercaseRoles = user.getRoles().stream()
                    .map(role -> Role.valueOf(role.name().toUpperCase()))
                    .toList();
                user.setRoles(uppercaseRoles);
        }

        // Insert only. A concurrent registration must never overwrite an existing staff account.
        db.persist(user);
        Users savedUser = user;
        if (new HashSet<>(savedUser.getRoles()).containsAll(List.of(Role.USER,Role.DOCTOR))){

            DoctorProfile doctorProfile = new DoctorProfile();
            doctorProfile.setId(UUID.randomUUID().toString());
            doctorProfile.setEmail(savedUser.getEmail());
            doctorProfile.setDoctorName(savedUser.getFirstName()+" "+savedUser.getLastName());
            doctorProfileRepo.save(doctorProfile);
            Doctor doctor = new Doctor();
            doctor.setDoctorId(doctorProfile.getId());
            doctor.setEmail(user.getEmail());
            doctor.setFirstName(user.getFirstName());
            doctor.setLastName(user.getLastName());
            doctor.setAccountStatus(AccountStatus.REGISTERED);
            doctorRepo.save(doctor);
        } else {
            UsersProfile userProfile = new UsersProfile();
            userProfile.setFullName(savedUser.getFirstName() + " " + savedUser.getLastName());
            userProfile.setEmail(savedUser.getEmail());
            profileRepo.save(userProfile);
        }
    }

    public boolean userExistence(String email) {
        Users user = repo.findByEmail(email);
        return user != null;
    }


    @Autowired
    private org.springframework.data.redis.core.StringRedisTemplate recovery;

    public boolean issueOtp(String email, int otp) {
        if (email == null || !userExistence(email)) return false;
        var redis = recovery.opsForValue();
        if (!Boolean.TRUE.equals(redis.setIfAbsent("otp:limit:" + email, "1", java.time.Duration.ofMinutes(1)))) {
            return false;
        }
        redis.set("otp:code:" + email, Integer.toString(otp), java.time.Duration.ofMinutes(5));
        return true;
    }

    public String verifyOtp(Users user) {
        String email = user.getEmail();
        String code = recovery.opsForValue().getAndDelete("otp:code:" + email);
        if (!Integer.toString(user.getOtp()).equals(code)) throw new IllegalArgumentException("Invalid code");
        String grant = UUID.randomUUID().toString();
        recovery.opsForValue().set("otp:grant:" + grant, email, java.time.Duration.ofMinutes(5));
        return grant;
    }

    @Transactional
    public void resetPassword(Users input, String grant) {
        if (grant == null || input.getEmail() == null || input.getPassword() == null ||
                input.getPassword().isBlank() ||
                !input.getEmail().equals(recovery.opsForValue().getAndDelete("otp:grant:" + grant))) {
            throw new IllegalArgumentException("Invalid recovery request");
        }
        Users user = repo.findByEmail(input.getEmail());
        if (user == null) throw new IllegalArgumentException();
        user.setPassword(encoder.encode(input.getPassword()));
        user.setSessionVersion(user.getSessionVersion()+1);
        user.setOtp(0);
        jwtService.invalidateAllRefreshTokensForUser(user.getEmail());
    }

    @Transactional
    public void logoutAll(String email){
        var user=repo.findByEmail(email);
        user.setSessionVersion(user.getSessionVersion()+1);
        jwtService.invalidateAllRefreshTokensForUser(email);
    }

    @Transactional
    public void changePassword(String email, String oldPassword, String newPassword) {
        Users user = repo.findByEmail(email);
        if (user == null)
            throw new UsernameNotFoundException("Unauthorised User");

        if (!encoder.matches(oldPassword, user.getPassword())) {
            throw new IllegalArgumentException("Old password is incorrect");
        }

        user.setPassword(encoder.encode(newPassword));
        user.setSessionVersion(user.getSessionVersion()+1);
        repo.save(user);
        jwtService.invalidateAllRefreshTokensForUser(email);
    }
}
