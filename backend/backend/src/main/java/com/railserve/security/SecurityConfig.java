package com.railserve.security;

import com.railserve.entity.Entities.User;
import com.railserve.repository.Repositories.UserRepository;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.List;
import javax.crypto.SecretKey;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.stereotype.Component;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.OncePerRequestFilter;

/** JWT issuing/parsing, the request filter and the filter chain, kept together. */
@Configuration @EnableMethodSecurity
public class SecurityConfig {

    @Component
    public static class JwtService {
        private final SecretKey key;
        private final long ttlMinutes;
        public JwtService(@Value("${railserve.jwt-secret}") String secret, @Value("${railserve.jwt-ttl-minutes}") long ttl) {
            if (secret.getBytes(StandardCharsets.UTF_8).length < 32) throw new IllegalStateException("JWT_SECRET must be set (32+ characters)");
            this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
            this.ttlMinutes = ttl;
        }
        public String create(User u) {
            return Jwts.builder().subject(String.valueOf(u.getId())).claim("role", u.getRole().name()).claim("tv", u.getTokenVersion())
                .expiration(new Date(System.currentTimeMillis() + ttlMinutes * 60_000)).signWith(key).compact();
        }
        public Claims parse(String token) { return Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload(); }
    }

    @Component
    public static class JwtFilter extends OncePerRequestFilter {
        private final JwtService jwt;
        private final UserRepository users;
        public JwtFilter(JwtService jwt, UserRepository users) { this.jwt = jwt; this.users = users; }

        @Override
        protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
                throws java.io.IOException, jakarta.servlet.ServletException {
            String h = req.getHeader("Authorization");
            if (h != null && h.startsWith("Bearer ")) {
                try {
                    Claims c = jwt.parse(h.substring(7));
                    Long uid = Long.valueOf(c.getSubject());
                    // valid only while the token version matches the user's current one (logout / replay bumps it)
                    if (users.tokenVersion(uid).filter(v -> v.equals(c.get("tv", Integer.class))).isPresent()) {
                        var auth = new UsernamePasswordAuthenticationToken(uid, null,
                            List.of(new SimpleGrantedAuthority("ROLE_" + c.get("role", String.class))));
                        SecurityContextHolder.getContext().setAuthentication(auth);
                    }
                } catch (JwtException | IllegalArgumentException ignored) { /* invalid token => anonymous => 401 */ }
            }
            chain.doFilter(req, res);
        }
    }

    @Bean PasswordEncoder passwordEncoder() { return new BCryptPasswordEncoder(); }

    @Bean
    SecurityFilterChain chain(HttpSecurity http, JwtFilter filter, RateLimitFilter limiter) throws Exception {
        return http.csrf(c -> c.disable()).cors(Customizer.withDefaults())
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .exceptionHandling(e -> e.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
            .authorizeHttpRequests(a -> a.requestMatchers("/api/auth/register", "/api/auth/login", "/api/auth/refresh", "/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html",
                    "/actuator/health/**", "/actuator/info").permitAll()
                .requestMatchers("/actuator/**").hasRole("SUPER_ADMIN")
                .anyRequest().authenticated())
            .addFilterBefore(filter, UsernamePasswordAuthenticationFilter.class)
            .addFilterBefore(limiter, JwtFilter.class).build();
    }

    @Bean
    CorsConfigurationSource corsConfigurationSource(@Value("${railserve.cors-origin}") String origin) {
        var c = new CorsConfiguration();
        c.setAllowedOrigins(List.of(origin)); c.setAllowedMethods(List.of("*")); c.setAllowedHeaders(List.of("*"));
        var src = new UrlBasedCorsConfigurationSource();
        src.registerCorsConfiguration("/**", c);
        return src;
    }
}
