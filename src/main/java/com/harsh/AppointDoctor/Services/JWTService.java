package com.harsh.AppointDoctor.Services;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.util.*;
import java.util.function.Function;

@Service
public class JWTService {

    @Value("${jwt.secret}")
    private String secretKey;

    @Value("${jwt.access.expiration:900000}") // 15 minutes default
    private long accessTokenExpiration;

    @Value("${jwt.refresh.expiration:604800000}") // 7 days default
    private long refreshTokenExpiration;

    private final org.springframework.data.redis.core.StringRedisTemplate tokens;

    public JWTService(org.springframework.data.redis.core.StringRedisTemplate tokens) {
        this.tokens = tokens;
    }

    private String version(String email) {
        return java.util.Objects.requireNonNullElse(tokens.opsForValue().get("auth:version:" + email), "0");
    }

    public String generateAccessToken(String email) {
        Map<String, Object> claims = new HashMap<>();
        claims.put("type", "access");

        return Jwts.builder()
                .claims()
                .add(claims)
                .subject(email)
                .issuedAt(new Date(System.currentTimeMillis()))
                .expiration(new Date(System.currentTimeMillis() + accessTokenExpiration))
                .and()
                .signWith(getKey())
                .compact();
    }

    public String generateRefreshToken(String email) {
        String tokenId = UUID.randomUUID().toString();
        Map<String, Object> claims = new HashMap<>();
        claims.put("type", "refresh");
        claims.put("tokenId", tokenId);

        String token = Jwts.builder()
                .claims()
                .add(claims)
                .subject(email)
                .issuedAt(new Date(System.currentTimeMillis()))
                .expiration(new Date(System.currentTimeMillis() + refreshTokenExpiration))
                .and()
                .signWith(getKey())
                .compact();

        // Store token ID for validation
        tokens.opsForValue().set("auth:refresh:" + tokenId, version(email),
                java.time.Duration.ofMillis(refreshTokenExpiration));
        return token;
    }

    private SecretKey getKey() {
        byte[] keyBytes = Decoders.BASE64.decode(secretKey);
        return Keys.hmacShaKeyFor(keyBytes);
    }

    public String extractEmail(String token) {
        return extractClaim(token, Claims::getSubject);
    }

    public String extractTokenType(String token) {
        return extractClaim(token, claims -> claims.get("type", String.class));
    }

    public String extractTokenId(String token) {
        return extractClaim(token, claims -> claims.get("tokenId", String.class));
    }

    private <T> T extractClaim(String token, Function<Claims, T> claimsResolver) {
        final Claims claims = extractAllClaims(token);
        return claimsResolver.apply(claims);
    }

    private Claims extractAllClaims(String token) {
        return Jwts.parser()
                .verifyWith(getKey())
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }

    public boolean validateAccessToken(String token, UserDetails userDetails) {
        final String email = extractEmail(token);
        final String tokenType = extractTokenType(token);
        return (email.equals(userDetails.getUsername())
                && "access".equals(tokenType)
                && !isTokenExpired(token));
    }

    public boolean validateRefreshToken(String token) {
        try {
            final String tokenType = extractTokenType(token);
            final String tokenId = extractTokenId(token);
            return "refresh".equals(tokenType)
                    && !isTokenExpired(token)
                    && version(extractEmail(token)).equals(tokens.opsForValue().get("auth:refresh:" + tokenId));
        } catch (Exception e) {
            return false;
        }
    }

    public void invalidateRefreshToken(String token) {
        try {
            String tokenId = extractTokenId(token);
            if (tokenId != null) {
                tokens.delete("auth:refresh:" + tokenId);
            }
        } catch (Exception e) {
            // Token might be malformed, ignore
        }
    }

    public void invalidateAllRefreshTokensForUser(String email) {
        tokens.opsForValue().increment("auth:version:" + email);
    }

    public boolean consumeRefreshToken(String token) {
        if (!validateRefreshToken(token)) return false;
        String value = tokens.opsForValue().getAndDelete("auth:refresh:" + extractTokenId(token));
        return version(extractEmail(token)).equals(value);
    }

    public boolean isTokenExpired(String token) {
        return extractExpiration(token).before(new Date());
    }

    private Date extractExpiration(String token) {
        return extractClaim(token, Claims::getExpiration);
    }
}