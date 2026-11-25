package com.ruoyi.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.annotation.PostConstruct;
import javax.crypto.SecretKey;
import javax.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * 无状态 JWT Token 签发、解析与校验服务
 */
@Component
public class JwtTokenService {

    @Value("${token.header:Authorization}")
    private String header;

    @Value("${token.secret:RuoYiLoadSim2026SecureSecretKeyForJWTHmacSha256Authentication!@#}")
    private String secret;

    @Value("${token.expireMinutes:480}")
    private long expireMinutes;

    private SecretKey secretKey;

    @PostConstruct
    public void init() {
        byte[] keyBytes = secret.getBytes(StandardCharsets.UTF_8);
        if (keyBytes.length < 32) {
            keyBytes = Arrays.copyOf(keyBytes, 32);
        }
        this.secretKey = Keys.hmacShaKeyFor(keyBytes);
    }

    public String createToken(LoginUser loginUser) {
        Map<String, Object> claims = new HashMap<>();
        claims.put("uid", loginUser.getUserId());
        claims.put("username", loginUser.getUsername());
        claims.put("roleKey", loginUser.getRoleKey());
        long pwdVer = (loginUser.getUser() != null && loginUser.getUser().getPwdVer() != null)
                ? loginUser.getUser().getPwdVer()
                : 0L;
        claims.put("pwdVer", pwdVer);

        long now = System.currentTimeMillis();
        Date issuedAt = new Date(now);
        Date expiration = new Date(now + expireMinutes * 60 * 1000L);

        return Jwts.builder()
                .setClaims(claims)
                .setId(UUID.randomUUID().toString())
                .setSubject(loginUser.getUsername())
                .setIssuedAt(issuedAt)
                .setExpiration(expiration)
                .signWith(secretKey, SignatureAlgorithm.HS256)
                .compact();
    }

    public Claims parseToken(String token) {
        return Jwts.parserBuilder()
                .setSigningKey(secretKey)
                .build()
                .parseClaimsJws(token)
                .getBody();
    }

    public String extractToken(HttpServletRequest request) {
        String bearer = request.getHeader(header);
        if (bearer != null && bearer.startsWith("Bearer ")) {
            return bearer.substring(7).trim();
        }
        return null;
    }
}
