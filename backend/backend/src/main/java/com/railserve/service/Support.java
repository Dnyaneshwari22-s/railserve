package com.railserve.service;

import static com.railserve.exception.GlobalExceptionHandler.ApiException.*;

import com.railserve.entity.Entities.*;
import com.railserve.repository.Repositories.*;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

/** Small cross-cutting services shared by bookings and orders. */
public final class Support {
    private Support() {}

    /** Writes the audit trail (status_history). Never logs OTPs or tokens. */
    @Service @RequiredArgsConstructor @Slf4j
    public static class AuditService {
        private final StatusHistoryRepository repo;

        public void log(String type, Long id, String from, String to, Long actor, String note) {
            var h = new StatusHistory();
            h.setEntityType(type); h.setEntityId(id); h.setFromStatus(from); h.setToStatus(to);
            h.setActorId(actor); h.setNote(note); h.setCreatedAt(LocalDateTime.now());
            repo.save(h);
            log.info("audit {} {} {}->{} by user {}", type, id, from, to, actor);
        }
    }

    /** Single-use, expiring, attempt-limited OTP. Only a BCrypt hash is stored. */
    @Service @RequiredArgsConstructor
    public static class OtpService {
        private static final SecureRandom RND = new SecureRandom();
        private static final int MAX_ATTEMPTS = 5;
        private final PasswordEncoder enc;
        @Value("${railserve.otp-ttl-minutes}") private long ttlMinutes;

        public String issue(Otp o) {
            String code = String.format("%06d", RND.nextInt(1_000_000));
            o.setOtpHash(enc.encode(code));
            o.setOtpExpiry(LocalDateTime.now().plusMinutes(ttlMinutes));
            o.setOtpAttempts(0);
            return code;
        }

        /** Callers must use noRollbackFor=ApiException so the attempt counter is persisted. */
        public void verify(Otp o, String code) {
            if (o.getOtpHash() == null) throw conflict("No active OTP (not issued or already used)");
            if (o.getOtpExpiry().isBefore(LocalDateTime.now())) throw bad("OTP expired");
            if (o.getOtpAttempts() >= MAX_ATTEMPTS) throw bad("Too many incorrect attempts; request a new OTP");
            if (!enc.matches(code, o.getOtpHash())) {
                o.setOtpAttempts(o.getOtpAttempts() + 1);
                throw bad("Incorrect OTP");
            }
            o.setOtpHash(null); // single use
        }

        public LocalDateTime expiry(Otp o) { return o.getOtpExpiry(); }
    }

    @Service @RequiredArgsConstructor
    public static class Lookup {
        private final UserRepository users;
        private final PartnerRepository partners;

        public User user(Long id) { return users.findById(id).orElseThrow(() -> notFound("User not found")); }
        public Partner partnerOf(User u) { return partners.findByUserId(u.getId()).orElseThrow(() -> forbidden("Not a service partner")); }
    }
}
