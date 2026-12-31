package com.harsh.AppointDoctor.Models;

import com.harsh.AppointDoctor.Enums.Role;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.Collection;
import java.util.Collections;

public class UserPrincipal implements UserDetails {

    private final Users user;

    public UserPrincipal(Users user){
        this.user= user;
    }

    @Override public boolean isEnabled() { return user.getUserStatus()!=com.harsh.AppointDoctor.Enums.UserAccountStatus.BLOCKED; }
    public long sessionVersion() { return user.getSessionVersion(); }

    public boolean isDoctor() {
        return user.getRoles().contains(Role.DOCTOR);
    }

    public boolean isUser(){
        return user.getRoles()!=null && user.getRoles().size()==1 && user.getRoles().contains(Role.USER);
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        if (user.getUserStatus()==com.harsh.AppointDoctor.Enums.UserAccountStatus.SUSPENDED && !isUser()) return Collections.emptyList();
        if (user.getUserStatus()==com.harsh.AppointDoctor.Enums.UserAccountStatus.SUSPENDED)
            return Collections.singleton(new SimpleGrantedAuthority("ROLE_SUSPENDED"));
        if (user.getRoles() == null || user.getRoles().isEmpty()) {
            return Collections.emptyList();
        }

        if (user.getRoles().contains(Role.RECEPTIONIST) && user.getRoles().size()!=1)
            return Collections.emptyList();
        return user.getRoles().stream()
                .filter(role -> role != Role.USER || isUser())
                .map(role -> new SimpleGrantedAuthority("ROLE_" + role.name()))
                .toList();
    }


    @Override
    public String getPassword() {
        return user.getPassword();
    }

    @Override
    public String getUsername() {
        return user.getEmail();
    }
}
