package com.harsh.AppointDoctor.Services;

import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Service;

@Service
public class AdminAccess {
    public enum Scope { FULL, SUPPORT, FINANCE, NONE }
    private final Map<String,Scope> scopes=new HashMap<>();

    public AdminAccess(@Value("${admin.full}") String full, @Value("${admin.support}") String support,
                       @Value("${admin.finance}") String finance){
        assign(full,Scope.FULL);
        assign(support,Scope.SUPPORT);
        assign(finance,Scope.FINANCE);
    }
    private void assign(String names,Scope scope){
        for(String name:names.split(",")){
            if(!name.isBlank() && scopes.putIfAbsent(name.strip().toLowerCase(Locale.ROOT),scope)!=null)
                throw new IllegalStateException("Duplicate administrator assignment");
        }
    }
    public Scope scope(String email){return scopes.getOrDefault(email.toLowerCase(Locale.ROOT),Scope.NONE);}

    public Collection<? extends GrantedAuthority> authorities(UserDetails user){
        if(!user.getAuthorities().contains(new SimpleGrantedAuthority("ROLE_ADMIN")))return user.getAuthorities();
        return switch(scope(user.getUsername())){
            case FULL -> user.getAuthorities();
            case NONE -> List.of();
            case SUPPORT,FINANCE -> List.of(new SimpleGrantedAuthority("ROLE_ADMIN_"+scope(user.getUsername())));
        };
    }
}
