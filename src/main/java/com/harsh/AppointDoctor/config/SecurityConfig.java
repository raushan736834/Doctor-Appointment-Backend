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
        config.setAllowedOriginPatterns(List.of(
                FRONTEND_URL
        ));
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS"));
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
                                .requestMatchers(HttpMethod.POST, "/webhook/razorpay").permitAll()
                                .requestMatchers("/auth/change-password").authenticated()
                                .requestMatchers("/api/public/onboarding/bulk", "/api/doctors/saveAllDoctors",
                                        "/api/user/addDoctor", "/api/user/saveAll", "/api/user/saveAllSpecialist").hasRole("ADMIN")
                                .requestMatchers("/api/notifications/**").authenticated()
                                .requestMatchers(HttpMethod.GET, "/api/slots/**").permitAll()
                                .requestMatchers(HttpMethod.POST, "/api/slots/lock").hasAnyRole("USER","DOCTOR","ADMIN")
                                .requestMatchers("/ws/**", "/auth/login", "/auth/signup", "/auth/forget", "/auth/forget/verify",
                                        "/auth/reset", "/auth/logout", "/auth/refresh-token", "/auth/me",
                                        "/api/public/**", "/document").permitAll()
                                .requestMatchers("/actuator/**").hasRole("ADMIN")
                                .requestMatchers("/admin/**", "/api/doctors/onboarding").hasRole("ADMIN")
                                .requestMatchers("/user/**","/api/user/**","/api/payment/**","/appointment/user/**","/api/ratings/**").hasAnyRole("USER", "ADMIN") // both roles can access
                                .requestMatchers(HttpMethod.PUT, "/api/doctors/updatePersonalInfo", "/api/doctors/updateProfessionalInfo",
                                        "/api/doctors/updateEducation", "/api/doctors/updateClinicInfo").hasRole("DOCTOR")
                                .requestMatchers("/api/doctor/**", "/api/doctors/**","/appointment/doctor/**").hasAnyRole("DOCTOR","ADMIN")
                                .requestMatchers("/appointment/common/**").hasAnyRole("USER","DOCTOR","ADMIN")
                                .anyRequest()
                                .authenticated()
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
