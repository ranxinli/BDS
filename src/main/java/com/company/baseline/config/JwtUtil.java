package com.company.baseline.config;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jws;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.Key;
import java.util.Date;
import java.util.List;

@Component
public class JwtUtil {
    private final Key key = Keys.hmacShaKeyFor("ReplaceWithYourVerySecretKeyReplaceWithYour".getBytes(StandardCharsets.UTF_8));
    private final long ttl = 1000L * 60 * 60 * 2; // 2小时

    public String generateToken(String userId, String username, String role, List<String> authorities) {
        return Jwts.builder()
                .setSubject(userId)
                .claim("username", username)
                .claim("role", role)
                .claim("authorities", authorities)
                .setExpiration(new Date(System.currentTimeMillis() + ttl))
                .signWith(key)
                .compact();
    }

    public Jws<Claims> parseToken(String token) {
        return Jwts.parserBuilder().setSigningKey(key).build().parseClaimsJws(token);
    }
}

