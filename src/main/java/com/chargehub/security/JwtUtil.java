package com.chargehub.security;

import com.chargehub.config.AppProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.Optional;

@Component
public class JwtUtil {

    private final SecretKey key;
    private final AppProperties.Jwt cfg;

    public JwtUtil(AppProperties props) {
        this.cfg = props.jwt();
        this.key = Keys.hmacShaKeyFor(cfg.secret().getBytes(StandardCharsets.UTF_8));
    }

    public String issue(Long userId, String role) {
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(String.valueOf(userId))
                .claim("role", role)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(cfg.ttl())))
                .signWith(key)
                .compact();
    }

    public long ttlSeconds() {
        return cfg.ttl().toSeconds();
    }

    /** 校验签名和过期时间，失败返回 empty，由调用方决定怎么处理 */
    public Optional<LoginUser> parse(String token) {
        try {
            Claims c = Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload();
            return Optional.of(new LoginUser(Long.valueOf(c.getSubject()), c.get("role", String.class)));
        } catch (JwtException | IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
