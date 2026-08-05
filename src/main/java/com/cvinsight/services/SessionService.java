package com.cvinsight.services;

import com.cvinsight.dtos.SessionResponse;
import com.cvinsight.entities.User;
import com.cvinsight.entities.UserSession;
import com.cvinsight.entities.enums.Role;
import com.cvinsight.exceptions.ResourceNotFoundException;
import com.cvinsight.respositories.UserSessionRepository;
import com.cvinsight.security.JwtService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Date;
import java.util.List;
import java.util.stream.Collectors;

import static org.springframework.http.HttpStatus.FORBIDDEN;

@Service
@RequiredArgsConstructor
public class SessionService {

    private final UserSessionRepository sessionRepository;
    private final JwtService jwtService;

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    public UserSession createSession(User user, String token, HttpServletRequest request) {
        String jti = jwtService.extractJti(token);
        Date exp = jwtService.extractExpiration(token);
        LocalDateTime expiresAt = exp == null
                ? LocalDateTime.now().plusHours(1)
                : LocalDateTime.ofInstant(Instant.ofEpochMilli(exp.getTime()), ZoneId.systemDefault());

        Role role = user.getRole() == null ? Role.CANDIDATE : user.getRole();
        UserSession session = UserSession.builder()
                .email(user.getEmail())
                .username(user.getUsername() == null || user.getUsername().isBlank()
                        ? user.getEmail()
                        : user.getUsername())
                .role(role.getLabel())
                .tokenJti(jti)
                .ipAddress(clientIp(request))
                .userAgent(truncate(request == null ? null : request.getHeader("User-Agent"), 500))
                .active(true)
                .createdAt(LocalDateTime.now())
                .lastSeenAt(LocalDateTime.now())
                .expiresAt(expiresAt)
                .build();
        return sessionRepository.save(session);
    }

    public boolean isSessionActive(String token) {
        if (token == null || token.isBlank() || !jwtService.isTokenValid(token)) {
            return false;
        }
        try {
            String jti = jwtService.extractJti(token);
            return sessionRepository.findByTokenJti(jti)
                    .map(s -> s.isActive() && (s.getExpiresAt() == null || s.getExpiresAt().isAfter(LocalDateTime.now())))
                    .orElse(true); // allow tokens issued before session tracking existed
        } catch (Exception e) {
            return false;
        }
    }

    public void touch(String token) {
        try {
            String jti = jwtService.extractJti(token);
            sessionRepository.findByTokenJti(jti).ifPresent(session -> {
                if (session.isActive()) {
                    session.setLastSeenAt(LocalDateTime.now());
                    sessionRepository.save(session);
                }
            });
        } catch (Exception ignored) {
            // ignore touch failures
        }
    }

    public void revokeByToken(String token) {
        if (token == null || token.isBlank()) return;
        try {
            String jti = jwtService.extractJti(token);
            sessionRepository.findByTokenJti(jti).ifPresent(this::revoke);
        } catch (Exception ignored) {
            // ignore
        }
    }

    public void revoke(Long sessionId, String requesterEmail, boolean admin) {
        UserSession session = sessionRepository.findById(sessionId)
                .orElseThrow(() -> new ResourceNotFoundException("Session not found"));
        if (!admin && !session.getEmail().equalsIgnoreCase(requesterEmail)) {
            throw new ResponseStatusException(FORBIDDEN, "Not your session");
        }
        revoke(session);
    }

    public void revokeAllForEmail(String email) {
        sessionRepository.findByEmailIgnoreCaseOrderByLastSeenAtDesc(email).forEach(session -> {
            if (session.isActive()) revoke(session);
        });
    }

    public void revokeOthers(String email, String currentToken) {
        String currentJti = safeJti(currentToken);
        sessionRepository.findByEmailIgnoreCaseOrderByLastSeenAtDesc(email).forEach(session -> {
            if (!session.isActive()) return;
            if (currentJti != null && currentJti.equals(session.getTokenJti())) return;
            revoke(session);
        });
    }

    public List<SessionResponse> listMine(String email, String currentToken) {
        String currentJti = safeJti(currentToken);
        return sessionRepository.findByEmailIgnoreCaseOrderByLastSeenAtDesc(email).stream()
                .map(s -> toResponse(s, currentJti))
                .collect(Collectors.toList());
    }

    public List<SessionResponse> listAll(String currentToken) {
        String currentJti = safeJti(currentToken);
        return sessionRepository.findAllByOrderByLastSeenAtDesc().stream()
                .limit(200)
                .map(s -> toResponse(s, currentJti))
                .collect(Collectors.toList());
    }

    public List<SessionResponse> listActive(String currentToken) {
        String currentJti = safeJti(currentToken);
        LocalDateTime now = LocalDateTime.now();
        return sessionRepository.findByActiveTrueOrderByLastSeenAtDesc().stream()
                .filter(s -> s.getExpiresAt() == null || s.getExpiresAt().isAfter(now))
                .map(s -> toResponse(s, currentJti))
                .collect(Collectors.toList());
    }

    private void revoke(UserSession session) {
        session.setActive(false);
        session.setRevokedAt(LocalDateTime.now());
        sessionRepository.save(session);
    }

    private SessionResponse toResponse(UserSession s, String currentJti) {
        return SessionResponse.builder()
                .id(s.getId())
                .email(s.getEmail())
                .username(s.getUsername())
                .role(s.getRole())
                .ipAddress(s.getIpAddress() == null ? "—" : s.getIpAddress())
                .userAgent(s.getUserAgent() == null ? "—" : s.getUserAgent())
                .active(s.isActive() && (s.getExpiresAt() == null || s.getExpiresAt().isAfter(LocalDateTime.now())))
                .current(currentJti != null && currentJti.equals(s.getTokenJti()))
                .createdAt(format(s.getCreatedAt()))
                .lastSeenAt(format(s.getLastSeenAt()))
                .expiresAt(format(s.getExpiresAt()))
                .build();
    }

    private String format(LocalDateTime time) {
        return time == null ? "" : time.format(FMT);
    }

    private String safeJti(String token) {
        try {
            return token == null || token.isBlank() ? null : jwtService.extractJti(token);
        } catch (Exception e) {
            return null;
        }
    }

    private String clientIp(HttpServletRequest request) {
        if (request == null) return "unknown";
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr() == null ? "unknown" : request.getRemoteAddr();
    }

    private String truncate(String value, int max) {
        if (value == null) return null;
        return value.length() <= max ? value : value.substring(0, max);
    }
}
