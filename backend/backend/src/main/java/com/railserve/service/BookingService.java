package com.railserve.service;

import static com.railserve.exception.GlobalExceptionHandler.ApiException.*;

import com.railserve.dto.Dtos.*;
import com.railserve.entity.Entities.*;
import com.railserve.entity.Enums.*;
import com.railserve.exception.GlobalExceptionHandler.ApiException;
import com.railserve.repository.Repositories.*;
import com.railserve.service.Support.*;
import jakarta.persistence.criteria.Predicate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service @RequiredArgsConstructor
public class BookingService {
    private final BookingRepository bookings;
    private final PartnerRepository partners;
    private final StationRepository stations;
    private final StatusHistoryRepository history;
    private final Lookup lookup;
    private final AuditService audit;
    private final OtpService otps;
    @Value("${railserve.service-minutes}") private long serviceMinutes;

    public static long estimate(int qty, LuggageCategory cat, boolean wheelchair) {
        return 50 + qty * cat.rate + (wheelchair ? 100 : 0);
    }

    @Transactional
    public Booking create(Long uid, BookingRequest r) {
        if (r.fromStationId().equals(r.toStationId())) throw bad("Boarding and destination station must differ");
        if (!stations.existsById(r.fromStationId()) || !stations.existsById(r.toStationId())) throw bad("Unknown station");

        var b = new Booking();
        b.setBookingCode("RS-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        b.setPassengerId(uid); b.setPnr(r.pnr()); b.setPassengerName(r.passengerName());
        b.setTrainNumber(r.trainNumber()); b.setJourneyDate(r.journeyDate());
        b.setFromStationId(r.fromStationId()); b.setToStationId(r.toStationId());
        b.setLuggageQty(r.luggageQty()); b.setLuggageCategory(r.luggageCategory()); b.setWheelchair(r.wheelchair());
        b.setCharge(estimate(r.luggageQty(), r.luggageCategory(), r.wheelchair()));
        b.setServiceStart(r.journeyDate().atTime(r.serviceTime()));
        b.setServiceEnd(b.getServiceStart().plusMinutes(serviceMinutes));
        b.setStatus(BookingStatus.PENDING); b.setPaymentStatus("PAID"); b.setCreatedAt(LocalDateTime.now());
        b = bookings.save(b);
        audit.log("BOOKING", b.getId(), null, "PENDING", uid, "created");
        return b;
    }

    @Transactional(readOnly = true)
    public Page<Booking> list(Long uid, BookingStatus status, Long stationId, Pageable pg) {
        User u = lookup.user(uid);
        Long partnerId = u.getRole() == Role.SERVICE_PARTNER ? lookup.partnerOf(u).getId() : null;
        Specification<Booking> spec = (r, q, cb) -> {
            List<Predicate> p = new ArrayList<>();
            if (status != null) p.add(cb.equal(r.get("status"), status));
            Long st = u.getRole() == Role.STATION_ADMIN ? u.getStationId() : stationId; // admins are pinned to their station
            if (st != null) p.add(cb.equal(r.get("fromStationId"), st));
            if (u.getRole() == Role.PASSENGER) p.add(cb.equal(r.get("passengerId"), u.getId()));
            if (partnerId != null) p.add(cb.equal(r.get("partnerId"), partnerId));
            return cb.and(p.toArray(new Predicate[0]));
        };
        return bookings.findAll(spec, pg);
    }

    @Transactional(readOnly = true)
    public Booking get(Long id, Long uid) { return load(id, lookup.user(uid)); }

    @Transactional(readOnly = true)
    public List<StatusHistory> history(Long id, Long uid) {
        load(id, lookup.user(uid));
        return history.findByEntityTypeAndEntityIdOrderByIdAsc("BOOKING", id);
    }

    @Transactional(readOnly = true)
    public List<PartnerDto> availablePartners(Long uid, Long stationId) {
        User u = lookup.user(uid);
        Long st = u.getRole() == Role.STATION_ADMIN ? u.getStationId() : stationId;
        if (st == null) throw bad("stationId is required");
        List<Partner> ps = partners.findByStationIdAndTypeAndAvailableTrue(st, "COOLIE");
        if (ps.isEmpty()) return List.of();
        Set<Long> busy = new HashSet<>(bookings.busyPartnerIds(ps.stream().map(Partner::getId).toList(), BookingStatus.ACTIVE)); // 1 query, not 1 per partner
        return ps.stream().map(p -> new PartnerDto(p.getId(), p.getName(), p.getStationId(), p.getType(), busy.contains(p.getId()))).toList();
    }

    /**
     * Assign (first time) or reassign. The partner row is locked so allocations for one partner are serialised.
     * READ_COMMITTED so the overlap query, run after the lock is granted, sees the other transaction's committed booking
     * (MySQL's default REPEATABLE READ would keep serving the older snapshot).
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Booking assign(Long id, Long partnerId, Long uid, boolean reassign) {
        User actor = lookup.user(uid);
        Booking b = load(id, actor);
        if (reassign == (b.getPartnerId() == null)) throw conflict(reassign ? "Booking has no partner; use assign" : "Booking already assigned; use reassign");
        move(b, BookingStatus.ASSIGNED, uid, (reassign ? "reassigned to partner " : "assigned to partner ") + partnerId);

        Partner p = partners.lockById(partnerId).orElseThrow(() -> notFound("Partner not found"));
        if (!p.isAvailable() || !"COOLIE".equals(p.getType()) || !p.getStationId().equals(b.getFromStationId()))
            throw bad("Partner is not an available coolie at this station");
        if (bookings.overlaps(p.getId(), BookingStatus.ACTIVE, b.getServiceStart(), b.getServiceEnd(), b.getId()))
            throw conflict("Partner already allocated to an overlapping active booking");
        b.setPartnerId(p.getId());
        return b;
    }

    @Transactional
    public Booking accept(Long id, Long uid) { return step(id, uid, BookingStatus.ACCEPTED); }

    @Transactional
    public Booking start(Long id, Long uid) { return step(id, uid, BookingStatus.IN_PROGRESS); }

    @Transactional
    public Booking cancel(Long id, Long uid) {
        Booking b = load(id, lookup.user(uid));
        move(b, BookingStatus.CANCELLED, uid, "cancelled");
        return b;
    }

    /** Passenger asks for the OTP to hand to the partner. Issuing again invalidates the previous one. */
    @Transactional
    public OtpResponse issueOtp(Long id, Long uid) {
        Booking b = load(id, lookup.user(uid));
        if (b.getStatus() != BookingStatus.IN_PROGRESS) throw conflict("OTP can only be issued while IN_PROGRESS");
        String code = otps.issue(b.getOtp());
        return new OtpResponse(code, otps.expiry(b.getOtp()));
    }

    @Transactional(noRollbackFor = ApiException.class) // keep the failed-attempt counter
    public Booking verifyOtp(Long id, String code, Long uid) {
        Booking b = load(id, lookup.user(uid));
        if (b.getStatus() != BookingStatus.IN_PROGRESS) throw conflict("Booking is " + b.getStatus() + "; cannot complete");
        otps.verify(b.getOtp(), code);
        move(b, BookingStatus.COMPLETED, uid, "completed via OTP");
        b.setCompletedAt(LocalDateTime.now());
        return b;
    }

    // ---- helpers ----
    private Booking step(Long id, Long uid, BookingStatus to) {
        Booking b = load(id, lookup.user(uid));
        move(b, to, uid, to.name().toLowerCase());
        return b;
    }

    private void move(Booking b, BookingStatus to, Long actor, String note) {
        if (!b.getStatus().can(to)) throw conflict("Invalid transition " + b.getStatus() + " -> " + to);
        audit.log("BOOKING", b.getId(), b.getStatus().name(), to.name(), actor, note);
        b.setStatus(to);
        if (to == BookingStatus.CANCELLED) b.setPaymentStatus("REFUNDED"); // booking and payment record change together
    }

    /** Loads a booking and enforces per-role ownership rules. */
    private Booking load(Long id, User u) {
        Booking b = bookings.findById(id).orElseThrow(() -> notFound("Booking not found"));
        boolean ok = switch (u.getRole()) {
            case SUPER_ADMIN -> true;
            case PASSENGER -> b.getPassengerId().equals(u.getId());
            case STATION_ADMIN -> b.getFromStationId().equals(u.getStationId());
            case SERVICE_PARTNER -> lookup.partnerOf(u).getId().equals(b.getPartnerId());
            default -> false;
        };
        if (!ok) throw forbidden("You cannot access this booking");
        return b;
    }
}
