package com.railserve.controller;

import com.railserve.dto.Dtos.*;
import com.railserve.entity.Entities.*;
import com.railserve.entity.Enums.*;
import com.railserve.repository.Repositories.*;
import com.railserve.service.*;
import com.railserve.service.AuthDashboardServices.*;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/** Thin REST layer: authorisation annotations + delegation to services. */
public final class Controllers {
    private Controllers() {}

    private static final String ADMINS = "hasAnyRole('STATION_ADMIN','SUPER_ADMIN')";

    @RestController @RequestMapping("/api/auth") @RequiredArgsConstructor
    public static class AuthController {
        private final AuthService auth;
        @PostMapping("/register") @ResponseStatus(HttpStatus.CREATED)
        public AuthResponse register(@Valid @RequestBody RegisterRequest r) { return auth.register(r); }
        @PostMapping("/login")
        public AuthResponse login(@Valid @RequestBody LoginRequest r) { return auth.login(r); }
        @PostMapping("/refresh")
        public AuthResponse refresh(@Valid @RequestBody RefreshRequest r) { return auth.refresh(r.refreshToken()); }
        @PostMapping("/logout") @ResponseStatus(HttpStatus.NO_CONTENT)
        public void logout(@AuthenticationPrincipal Long uid) { auth.logout(uid); }
    }

    @RestController @RequestMapping("/api/bookings") @RequiredArgsConstructor
    public static class BookingController {
        private final BookingService svc;
        private final IdempotencyService idem;

        @GetMapping("/estimate")
        public long estimate(@RequestParam int qty, @RequestParam LuggageCategory category, @RequestParam(defaultValue = "false") boolean wheelchair) {
            return BookingService.estimate(qty, category, wheelchair);
        }

        @PostMapping @PreAuthorize("hasRole('PASSENGER')") @ResponseStatus(HttpStatus.CREATED)
        public BookingDto create(@AuthenticationPrincipal Long uid, @Valid @RequestBody BookingRequest r,
                                 @RequestHeader(value = "Idempotency-Key", required = false) String key) {
            return idem.execute(uid, "POST /api/bookings", key, r, BookingDto.class, () -> BookingDto.of(svc.create(uid, r)));
        }

        @GetMapping @PreAuthorize("hasAnyRole('PASSENGER','STATION_ADMIN','SUPER_ADMIN','SERVICE_PARTNER')")
        public Page<BookingDto> list(@AuthenticationPrincipal Long uid, @RequestParam(required = false) BookingStatus status,
                                     @RequestParam(required = false) Long stationId,
                                     @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "10") int size) {
            return svc.list(uid, status, stationId, PageRequest.of(page, Math.min(size, 100), Sort.by("id").descending())).map(BookingDto::of);
        }

        @GetMapping("/{id}") public BookingDto get(@AuthenticationPrincipal Long uid, @PathVariable Long id) { return BookingDto.of(svc.get(id, uid)); }
        @GetMapping("/{id}/history") public List<StatusHistory> history(@AuthenticationPrincipal Long uid, @PathVariable Long id) { return svc.history(id, uid); }

        @PostMapping("/{id}/assign") @PreAuthorize(ADMINS)
        public BookingDto assign(@AuthenticationPrincipal Long uid, @PathVariable Long id, @Valid @RequestBody AssignRequest r) {
            return BookingDto.of(svc.assign(id, r.partnerId(), uid, false));
        }
        @PostMapping("/{id}/reassign") @PreAuthorize(ADMINS)
        public BookingDto reassign(@AuthenticationPrincipal Long uid, @PathVariable Long id, @Valid @RequestBody AssignRequest r) {
            return BookingDto.of(svc.assign(id, r.partnerId(), uid, true));
        }
        @PostMapping("/{id}/accept") @PreAuthorize("hasRole('SERVICE_PARTNER')")
        public BookingDto accept(@AuthenticationPrincipal Long uid, @PathVariable Long id) { return BookingDto.of(svc.accept(id, uid)); }
        @PostMapping("/{id}/start") @PreAuthorize("hasRole('SERVICE_PARTNER')")
        public BookingDto start(@AuthenticationPrincipal Long uid, @PathVariable Long id) { return BookingDto.of(svc.start(id, uid)); }
        @PostMapping("/{id}/otp") @PreAuthorize("hasRole('PASSENGER')")
        public OtpResponse otp(@AuthenticationPrincipal Long uid, @PathVariable Long id) { return svc.issueOtp(id, uid); }
        @PostMapping("/{id}/verify-otp") @PreAuthorize("hasRole('SERVICE_PARTNER')")
        public BookingDto verify(@AuthenticationPrincipal Long uid, @PathVariable Long id, @Valid @RequestBody OtpRequest r) {
            return BookingDto.of(svc.verifyOtp(id, r.otp(), uid));
        }
        @PostMapping("/{id}/cancel") @PreAuthorize("hasAnyRole('PASSENGER','STATION_ADMIN','SUPER_ADMIN')")
        public BookingDto cancel(@AuthenticationPrincipal Long uid, @PathVariable Long id) { return BookingDto.of(svc.cancel(id, uid)); }
    }

    @RestController @RequiredArgsConstructor
    public static class LookupController {
        private final BookingService bookings;
        private final StationRepository stations;
        private final CatalogService catalog;

        @GetMapping("/api/partners/available") @PreAuthorize(ADMINS)
        public List<PartnerDto> partners(@AuthenticationPrincipal Long uid, @RequestParam(required = false) Long stationId) { return bookings.availablePartners(uid, stationId); }
        @GetMapping("/api/stations") public List<Station> stations() { return stations.findAll(); }
        @GetMapping("/api/products") public List<Product> products(@RequestParam(required = false) OrderType type) { return catalog.list(type); }
    }

    @RestController @RequiredArgsConstructor
    public static class OrderController {
        private final OrderService svc;
        private final IdempotencyService idem;

        @PostMapping("/api/food/orders") @PreAuthorize("hasRole('PASSENGER')") @ResponseStatus(HttpStatus.CREATED)
        public OrderDto food(@AuthenticationPrincipal Long uid, @Valid @RequestBody OrderRequest r, @RequestHeader(value = "Idempotency-Key", required = false) String key) {
            return idem.execute(uid, "POST /api/food/orders", key, r, OrderDto.class, () -> svc.create(uid, OrderType.FOOD, r)); }
        @PostMapping("/api/grocery/orders") @PreAuthorize("hasRole('PASSENGER')") @ResponseStatus(HttpStatus.CREATED)
        public OrderDto grocery(@AuthenticationPrincipal Long uid, @Valid @RequestBody OrderRequest r, @RequestHeader(value = "Idempotency-Key", required = false) String key) {
            return idem.execute(uid, "POST /api/grocery/orders", key, r, OrderDto.class, () -> svc.create(uid, OrderType.GROCERY, r)); }

        @GetMapping("/api/orders")
        public Page<OrderDto> list(@AuthenticationPrincipal Long uid, @RequestParam(required = false) OrderType type, @RequestParam(required = false) OrderStatus status,
                                   @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "10") int size) {
            return svc.list(uid, type, status, PageRequest.of(page, Math.min(size, 100), Sort.by("id").descending()));
        }
        @GetMapping("/api/orders/{id}") public OrderDto get(@AuthenticationPrincipal Long uid, @PathVariable Long id) { return svc.get(id, uid); }
        @GetMapping("/api/orders/{id}/history") public List<StatusHistory> history(@AuthenticationPrincipal Long uid, @PathVariable Long id) { return svc.history(id, uid); }

        @PatchMapping("/api/orders/{id}/status") @PreAuthorize("hasAnyRole('KITCHEN_OR_STORE_ADMIN','STATION_ADMIN','SUPER_ADMIN')")
        public OrderDto status(@AuthenticationPrincipal Long uid, @PathVariable Long id, @Valid @RequestBody StatusRequest r) { return svc.updateStatus(id, r.status(), uid); }
        @PostMapping("/api/orders/{id}/assign") @PreAuthorize(ADMINS)
        public OrderDto assign(@AuthenticationPrincipal Long uid, @PathVariable Long id, @Valid @RequestBody AssignRequest r) { return svc.assign(id, r.partnerId(), uid); }
        @GetMapping("/api/partners/delivery") @PreAuthorize(ADMINS)
        public List<Partner> deliveryPartners(@AuthenticationPrincipal Long uid, @RequestParam(required = false) Long stationId) { return svc.deliveryPartners(uid, stationId); }
        @PostMapping("/api/orders/{id}/cancel") @PreAuthorize("hasAnyRole('PASSENGER','KITCHEN_OR_STORE_ADMIN','STATION_ADMIN','SUPER_ADMIN')")
        public OrderDto cancel(@AuthenticationPrincipal Long uid, @PathVariable Long id) { return svc.cancel(id, uid); }
        @PostMapping("/api/orders/{id}/otp") @PreAuthorize("hasRole('PASSENGER')")
        public OtpResponse otp(@AuthenticationPrincipal Long uid, @PathVariable Long id) { return svc.issueOtp(id, uid); }
        @PostMapping("/api/orders/{id}/verify-otp") @PreAuthorize("hasRole('SERVICE_PARTNER')")
        public OrderDto verify(@AuthenticationPrincipal Long uid, @PathVariable Long id, @Valid @RequestBody OtpRequest r) { return svc.verifyOtp(id, r.otp(), uid); }
    }

    @RestController @RequestMapping("/api/admin") @RequiredArgsConstructor
    public static class DashboardController {
        private final DashboardService svc;
        @GetMapping("/dashboard") @PreAuthorize("hasAnyRole('SUPER_ADMIN','STATION_ADMIN','KITCHEN_OR_STORE_ADMIN')")
        public Dashboard dashboard(@AuthenticationPrincipal Long uid) { return svc.build(uid); }
    }
}
