package com.railserve.service;

import static com.railserve.exception.GlobalExceptionHandler.ApiException.*;

import com.railserve.dto.Dtos.*;
import com.railserve.entity.Entities.*;
import com.railserve.entity.Enums.*;
import com.railserve.repository.Repositories.*;
import com.railserve.security.SecurityConfig.JwtService;
import com.railserve.exception.GlobalExceptionHandler.ApiException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

public final class AuthDashboardServices {
    private AuthDashboardServices() {}

    @Service @RequiredArgsConstructor
    public static class AuthService {
        private static final SecureRandom RND = new SecureRandom();
        private final UserRepository users;
        private final RefreshTokenRepository refresh;
        private final PasswordEncoder enc;
        private final JwtService jwt;
        @Value("${railserve.refresh-ttl-days}") private long refreshDays;
        @Value("${railserve.max-failed-logins}") private int maxFailed;
        @Value("${railserve.lockout-minutes}") private long lockMinutes;

        /** Public registration always creates a PASSENGER; staff accounts come from the seeder / super admin. */
        @Transactional
        public AuthResponse register(RegisterRequest r) {
            if (users.findByEmail(r.email().toLowerCase()).isPresent()) throw conflict("Email already registered");
            var u = new User();
            u.setName(r.name()); u.setEmail(r.email().toLowerCase()); u.setRole(Role.PASSENGER);
            u.setPasswordHash(enc.encode(r.password()));
            return issue(users.save(u), UUID.randomUUID().toString());
        }

        /** The account row is locked, so parallel failed attempts are counted exactly. The counter commits even though we throw. */
        @Transactional(noRollbackFor = {BadCredentialsException.class, ApiException.class})
        public AuthResponse login(LoginRequest r) {
            User u = users.lockByEmail(r.email().toLowerCase()).orElseThrow(() -> new BadCredentialsException("bad"));
            LocalDateTime now = LocalDateTime.now();
            if (u.getLockedUntil() != null && u.getLockedUntil().isAfter(now))
                throw new ApiException(HttpStatus.LOCKED, "Account temporarily locked after repeated failed logins");
            if (!enc.matches(r.password(), u.getPasswordHash())) {
                u.setFailedAttempts(u.getFailedAttempts() + 1);
                if (u.getFailedAttempts() >= maxFailed) { u.setLockedUntil(now.plusMinutes(lockMinutes)); u.setFailedAttempts(0); }
                throw new BadCredentialsException("bad");
            }
            u.setFailedAttempts(0); u.setLockedUntil(null);
            return issue(u, UUID.randomUUID().toString());
        }

        /** Rotation: each refresh token works once. Presenting a used one means theft or a race: revoke the family and all access tokens. */
        @Transactional(noRollbackFor = ApiException.class)
        public AuthResponse refresh(String raw) {
            RefreshToken t = refresh.findByTokenHash(sha256(raw)).orElseThrow(() -> unauthorized("Invalid refresh token"));
            if (t.isRevoked() || t.getExpiresAt().isBefore(LocalDateTime.now())) throw unauthorized("Refresh token expired or revoked");
            if (refresh.markUsed(t.getId(), LocalDateTime.now()) == 0) {
                refresh.revokeFamily(t.getFamilyId());
                users.bumpTokenVersion(t.getUserId());
                throw unauthorized("Refresh token reuse detected; sessions revoked");
            }
            User u = users.findById(t.getUserId()).orElseThrow(() -> unauthorized("Unknown user"));
            return issue(u, t.getFamilyId());
        }

        /** Signs the user out everywhere: refresh tokens revoked, issued access tokens invalidated via the token version. */
        @Transactional
        public void logout(Long uid) {
            refresh.revokeAllForUser(uid);
            users.bumpTokenVersion(uid);
        }

        @Scheduled(fixedDelay = 3_600_000)
        @Transactional
        public void purgeExpired() { refresh.deleteByExpiresAtBefore(LocalDateTime.now().minusDays(1)); }

        private AuthResponse issue(User u, String family) {
            byte[] b = new byte[32];
            RND.nextBytes(b);
            String raw = Base64.getUrlEncoder().withoutPadding().encodeToString(b);
            var t = new RefreshToken();
            t.setUserId(u.getId()); t.setTokenHash(sha256(raw)); t.setFamilyId(family);
            t.setExpiresAt(LocalDateTime.now().plusDays(refreshDays)); t.setCreatedAt(LocalDateTime.now());
            refresh.save(t);
            return new AuthResponse(jwt.create(u), raw, u.getRole().name(), u.getName(), u.getId(), u.getStationId());
        }

        private static ApiException unauthorized(String m) { return new ApiException(HttpStatus.UNAUTHORIZED, m); }

        private static String sha256(String s) {
            try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8))); }
            catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
        }
    }

    public record Dashboard(long totalBookings, long totalOrders, Map<String, Long> bookingsByStatus, Map<String, Long> ordersByStatus,
                            long serviceEarnings, long sales, Map<Long, Long> bookingsByStation, List<PartnerDto> partners) {}

    @Service @RequiredArgsConstructor
    public static class DashboardService {
        private final BookingRepository bookings;
        private final OrderRepository orders;
        private final StationRepository stations;
        private final PartnerRepository partners;
        private final Support.Lookup lookup;

        @Transactional(readOnly = true)
        public Dashboard build(Long uid) {
            User u = lookup.user(uid);
            List<Long> ids = u.getRole() == Role.SUPER_ADMIN
                ? stations.findAll().stream().map(Station::getId).toList() : List.of(u.getStationId());

            Map<String, Long> bs = new LinkedHashMap<>(), os = new LinkedHashMap<>();
            Arrays.stream(BookingStatus.values()).forEach(s -> bs.put(s.name(), 0L));
            Arrays.stream(OrderStatus.values()).forEach(s -> os.put(s.name(), 0L));
            long earnings = 0, sales = 0;
            for (Object[] r : bookings.stats(ids)) {
                bs.put(r[0].toString(), ((Number) r[1]).longValue());
                if (r[0] == BookingStatus.COMPLETED) earnings = ((Number) r[2]).longValue();
            }
            for (Object[] r : orders.stats(ids)) {
                os.put(r[0].toString(), ((Number) r[1]).longValue());
                if (r[0] == OrderStatus.DELIVERED) sales = ((Number) r[2]).longValue();
            }
            Map<Long, Long> byStation = new LinkedHashMap<>();
            for (Object[] r : bookings.countByStation(ids)) byStation.put((Long) r[0], ((Number) r[1]).longValue());

            List<Partner> all = partners.findByStationIdIn(ids);
            Set<Long> busy = all.isEmpty() ? Set.of() : new HashSet<>(bookings.busyPartnerIds(all.stream().map(Partner::getId).toList(), BookingStatus.ACTIVE));
            List<PartnerDto> ps = all.stream().map(p -> new PartnerDto(p.getId(), p.getName(), p.getStationId(), p.getType(), busy.contains(p.getId()))).toList();
            return new Dashboard(bs.values().stream().mapToLong(Long::longValue).sum(), os.values().stream().mapToLong(Long::longValue).sum(),
                bs, os, earnings, sales, byStation, ps);
        }
    }
}
