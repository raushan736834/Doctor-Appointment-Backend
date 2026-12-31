package com.harsh.AppointDoctor.config;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

    @Value("${FRONTEND_URL}")
    private String FRONTEND_URL;

    @Autowired
    private JwtFilter jwtFilter;


    @Bean
    public BCryptPasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(12); // strength is 12
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(List.of(
                FRONTEND_URL
        ));
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("Authorization", "Content-Type", "X-Requested-With", "Idempotency-Key"));
        config.setExposedHeaders(List.of("Authorization", "Set-Cookie"));
        config.setAllowCredentials(true);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }


    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity httpSecurity) throws Exception {
        return httpSecurity
                .csrf(AbstractHttpConfigurer::disable)
                .exceptionHandling(errors -> errors.authenticationEntryPoint((req, res, error) -> {
                    res.setStatus(401);
                    res.setContentType("application/json");
                    res.getWriter().write("{\"success\":false,\"errorCode\":\"LOGIN_REQUIRED\"}");
                }))
                .cors(cors -> cors.configurationSource(corsConfigurationSource()))
                .authorizeHttpRequests(request -> request
                                // Preserve the original HTTP error on internal servlet redispatch.
                                .dispatcherTypeMatchers(jakarta.servlet.DispatcherType.ERROR).permitAll()
                                .requestMatchers(HttpMethod.POST, "/webhook/razorpay").permitAll()
                                .requestMatchers("/appointment/doctor/assistant").hasRole("DOCTOR")
                                .requestMatchers(HttpMethod.GET, "/appointment/user/appointments",
                                        "/appointment/user/appointments/*/receipt", "/appointment/user/appointments/*/cancellation-policy", "/api/payment/history")
                                        .hasAnyRole("SUSPENDED","USER")
                                .requestMatchers(HttpMethod.PUT,"/appointment/common/cancel-appointment")
                                        .hasAnyRole("SUSPENDED","USER","DOCTOR","ADMIN")
                                .requestMatchers("/auth/change-password","/auth/logout-all").authenticated()
                                .requestMatchers("/api/public/onboarding/bulk", "/api/doctors/saveAllDoctors",
                                        "/api/user/addDoctor", "/api/user/saveAll", "/api/user/saveAllSpecialist").hasRole("ADMIN")
                                .requestMatchers("/api/notifications/**").authenticated()
                                .requestMatchers(HttpMethod.GET, "/api/slots/**").permitAll()
                                .requestMatchers(HttpMethod.POST, "/api/slots/checkout").hasRole("USER")
                                .requestMatchers(HttpMethod.POST, "/api/slots/lock").hasAnyRole("USER","DOCTOR","ADMIN")
                                .requestMatchers("/ws/**", "/auth/login", "/auth/signup", "/auth/forget", "/auth/forget/verify",
                                        "/auth/reset", "/auth/logout", "/auth/refresh-token", "/auth/me",
                                        "/api/public/**", "/document").permitAll()
                                .requestMatchers("/admin/dashboard","/admin/scope","/admin/search")
                                        .hasAnyRole("ADMIN","ADMIN_FINANCE","ADMIN_SUPPORT")
                                .requestMatchers("/admin/reports/financial-audit","/admin/reports/payments","/admin/payments/*/reconcile",
                                        "/admin/appointments/*/full-refund").hasAnyRole("ADMIN","ADMIN_FINANCE")
                                .requestMatchers(HttpMethod.GET,"/admin/appointments/*/details")
                                        .hasAnyRole("ADMIN","ADMIN_SUPPORT","ADMIN_FINANCE")
                                .requestMatchers("/admin/bookings/**","/admin/appointments/*/change","/admin/appointments/*/slots")
                                        .hasAnyRole("ADMIN","ADMIN_SUPPORT")
                                .requestMatchers("/admin/reports/support","/admin/support/*","/admin/reports/patients",
                                        "/admin/reports/appointments","/admin/reports/directory").hasAnyRole("ADMIN","ADMIN_SUPPORT")
                                .requestMatchers("/actuator/**").hasRole("ADMIN")
                                .requestMatchers("/admin/**", "/api/doctors/onboarding").hasRole("ADMIN")
                                .requestMatchers("/appointment/user/appointments/*/follow-up/**", "/appointment/user/appointments/*/follow-up",
                                    "/appointment/user/appointments/*/instructions", "/appointment/user/appointments/*/prescription",
                                    "/appointment/user/appointments/*/prescription/**").hasRole("USER")
                                .requestMatchers("/front-desk/team/**","/front-desk/team").hasRole("DOCTOR")
                                .requestMatchers("/front-desk/**").hasAnyRole("DOCTOR","RECEPTIONIST")
                                .requestMatchers("/appointment/doctor/attendance","/appointment/doctor/attendance/**").hasRole("DOCTOR")
                                .requestMatchers("/appointment/doctor/reviews", "/appointment/doctor/reviews/**",
                                    "/appointment/doctor/workspace/reviews").hasRole("DOCTOR")
                                .requestMatchers(HttpMethod.POST, "/api/ratings").hasRole("USER")
                                .requestMatchers("/appointment/doctor/earnings/**", "/appointment/doctor/earnings").hasRole("DOCTOR")
                                .requestMatchers("/appointment/user/appointments/*/cash-receipt").hasRole("USER")
                                .requestMatchers("/appointment/doctor/consultations/**", "/appointment/doctor/prescription-templates",
                                    "/appointment/doctor/prescription-templates/**").hasRole("DOCTOR")
                                .requestMatchers("/appointment/doctor/patients/**").hasRole("DOCTOR")
                                .requestMatchers("/appointment/user/patient-identities").hasRole("USER")
                                .requestMatchers("/appointment/user/reschedule-requests/**").hasRole("USER")
                                .requestMatchers("/user/**","/api/user/**","/api/payment/**","/appointment/user/**","/api/ratings/**").hasRole("USER")
                                .requestMatchers(HttpMethod.PUT, "/api/doctors/updatePersonalInfo", "/api/doctors/updateProfessionalInfo",
                                        "/api/doctors/updateEducation", "/api/doctors/updateClinicInfo").hasRole("DOCTOR")
                                .requestMatchers("/api/doctor/**", "/api/doctors/**","/appointment/doctor/**").hasAnyRole("DOCTOR","ADMIN")
                                .requestMatchers("/appointment/common/**").hasAnyRole("USER","DOCTOR","ADMIN")
                                .requestMatchers("/api/v1/auth/me").authenticated()
                                .anyRequest().hasAnyRole("USER","DOCTOR","ADMIN")
                ) // Require authentication for all other endpoints

                .sessionManagement(session ->
                        session.sessionCreationPolicy(SessionCreationPolicy.STATELESS)) // Stateless authentication
                .addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class)
                .build();
    }

    //    Authentication Provider
    @Bean
    public AuthenticationProvider authenticationProvider(UserDetailsService userDetailsService,
                                                         PasswordEncoder passwordEncoder) {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider();
        provider.setUserDetailsService(userDetailsService);
        provider.setPasswordEncoder(passwordEncoder);
        return provider;
    }


    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration configuration) throws Exception {
        return configuration.getAuthenticationManager();
    }
}
