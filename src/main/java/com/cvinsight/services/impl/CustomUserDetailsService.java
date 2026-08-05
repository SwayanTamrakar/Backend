package com.cvinsight.services.impl;

import com.cvinsight.entities.enums.Role;
import com.cvinsight.respositories.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
public class CustomUserDetailsService implements UserDetailsService {
    private final UserRepository repository;

    @Override
    public UserDetails loadUserByUsername(String email) throws UsernameNotFoundException {
        var user = repository.findByEmail(email)
                .orElseThrow(() -> new UsernameNotFoundException("User not found"));

        Role role = user.getRole() == null ? Role.CANDIDATE : user.getRole();
        String password = user.getPassword() == null || user.getPassword().isBlank()
                ? "{noop}oauth"
                : user.getPassword();

        return User.builder()
                .username(user.getEmail())
                .password(password)
                .authorities(List.of(new SimpleGrantedAuthority(role.authority())))
                .disabled("Suspended".equalsIgnoreCase(user.getStatus()))
                .build();
    }
}
