package com.cvinsight.security;

import com.cvinsight.entities.User;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Service;

import java.security.Key;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@Service
public class JwtService {
    private static final String SECRET =
            "mysecretkeymysecretkeymysecretkey123456";

    /** 1 hour */
    public static final long EXPIRATION_MS = 1000L * 60 * 60;

    private final Key key = Keys.hmacShaKeyFor(SECRET.getBytes());

    public String generateToken(User user) {
        Map<String, Object> claims = new HashMap<>();
        claims.put("role", user.getRole() == null ? "CANDIDATE" : user.getRole().name());
        claims.put("jti", UUID.randomUUID().toString());

        return Jwts.builder()
                .claims(claims)
                .subject(user.getEmail())
                .id((String) claims.get("jti"))
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + EXPIRATION_MS))
                .signWith(key)
                .compact();
    }

    public String extractEmail(String token) {
        return extractClaims(token).getSubject();
    }

    public String extractJti(String token) {
        Claims claims = extractClaims(token);
        String jti = claims.getId();
        if (jti == null || jti.isBlank()) {
            Object claim = claims.get("jti");
            jti = claim == null ? null : String.valueOf(claim);
        }
        if (jti == null || jti.isBlank()) {
            throw new IllegalArgumentException("Token has no session id");
        }
        return jti;
    }

    public Date extractExpiration(String token) {
        return extractClaims(token).getExpiration();
    }

    public boolean isTokenValid(String token) {
        try {
            Claims claims = extractClaims(token);
            Date exp = claims.getExpiration();
            return exp == null || exp.after(new Date());
        } catch (Exception e) {
            return false;
        }
    }

    private Claims extractClaims(String token) {
        return Jwts.parser()
                .setSigningKey(key)
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }
}
