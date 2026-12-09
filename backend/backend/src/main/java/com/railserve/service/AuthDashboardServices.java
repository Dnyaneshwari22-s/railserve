package com.railserve.service;

import static com.railserve.exception.GlobalExceptionHandler.ApiException.*;

import com.railserve.dto.Dtos.*;
import com.railserve.entity.Entities.*;
import com.railserve.entity.Enums.*;
import com.railserve.repository.Repositories.*;
import com.railserve.security.SecurityConfig.JwtService;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

public final class AuthDashboardServices {
    private AuthDashboardServices() {}

    @Service @RequiredArgsConstructor
    public static class AuthService {
        private final UserRepository users;
        private final PasswordEncoder enc;
        private final JwtService jwt;

        /** Public registration always creates a PASSENGER; staff accounts come from the seeder / super admin. */
        @Transactional
        public AuthResponse register(RegisterRequest r) {
            if (users.findByEmail(r.email().toLowerCase()).isPresent()) throw conflict("Email already registered");
            var u = new User();
            u.setName(r.name()); u.setEmail(r.email().toLowerCase()); u.setRole(Role.PASSENGER);
            u.setPasswordHash(enc.encode(r.password()));
            return response(users.save(u));
        }

        public AuthResponse login(LoginRequest r) {
            User u = users.findByEmail(r.email().toLowerCase()).orElseThrow(() -> new BadCredentialsException("bad"));
            if (!enc.matches(r.password(), u.getPasswordHash())) throw new BadCredentialsException("bad");
            return response(u);
        }

        private AuthResponse response(User u) {
            return new AuthResponse(jwt.create(u), u.getRole().name(), u.getName(), u.getId(), u.getStationId());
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
            for (Object[] r : bookings.countByStation()) if (ids.contains((Long) r[0])) byStation.put((Long) r[0], ((Number) r[1]).longValue());

            List<PartnerDto> ps = partners.findAll().stream().filter(p -> ids.contains(p.getStationId()))
                .map(p -> new PartnerDto(p.getId(), p.getName(), p.getStationId(), p.getType(),
                    bookings.existsByPartnerIdAndStatusIn(p.getId(), BookingStatus.ACTIVE))).toList();
            return new Dashboard(bs.values().stream().mapToLong(Long::longValue).sum(), os.values().stream().mapToLong(Long::longValue).sum(),
                bs, os, earnings, sales, byStation, ps);
        }
    }
}
