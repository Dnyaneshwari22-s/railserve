package com.railserve.entity;

import com.railserve.entity.Enums.*;
import jakarta.persistence.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.Getter;
import lombok.Setter;

/** Simple JPA entities; nested static classes keep the file count low. */
public final class Entities {
    private Entities() {}

    @Entity(name = "Station") @Table(name = "stations") @Getter @Setter
    public static class Station {
        @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
        private String code;
        private String name;
    }

    @Entity(name = "User") @Table(name = "users") @Getter @Setter
    public static class User {
        @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
        private String name;
        private String email;
        private String passwordHash;
        @Enumerated(EnumType.STRING) private Role role;
        private Long stationId;
        private int tokenVersion;       // bumped on logout / refresh-token replay: invalidates all issued access tokens
        private int failedAttempts;
        private LocalDateTime lockedUntil;
    }

    @Entity(name = "Partner") @Table(name = "partners") @Getter @Setter
    public static class Partner {
        @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
        private Long userId;
        private Long stationId;
        private String name;
        private String type; // COOLIE or DELIVERY
        private boolean available = true;
    }

    @Embeddable @Getter @Setter
    public static class Otp {
        private String otpHash;
        private LocalDateTime otpExpiry;
        private int otpAttempts;
    }

    @Entity(name = "Booking") @Table(name = "bookings") @Getter @Setter
    public static class Booking {
        @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
        private String bookingCode;
        private Long passengerId;
        private String pnr;
        private String passengerName;
        private String trainNumber;
        private LocalDate journeyDate;
        private Long fromStationId;
        private Long toStationId;
        private int luggageQty;
        @Enumerated(EnumType.STRING) private LuggageCategory luggageCategory;
        private boolean wheelchair;
        private long charge;
        private String paymentStatus; // simulated: PAID at creation, REFUNDED on cancellation
        @Enumerated(EnumType.STRING) private BookingStatus status;
        private Long partnerId;
        private LocalDateTime serviceStart;
        private LocalDateTime serviceEnd;
        @Embedded private Otp otp = new Otp();
        private LocalDateTime completedAt;
        private LocalDateTime createdAt;
        @Version private Long version;
    }

    @Entity(name = "Product") @Table(name = "products") @Getter @Setter
    public static class Product {
        @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
        @Enumerated(EnumType.STRING) private OrderType type;
        private String name;
        private long price;
        private int stock;
    }

    @Entity(name = "RsOrder") @Table(name = "orders") @Getter @Setter
    public static class Order {
        @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
        @Enumerated(EnumType.STRING) private OrderType type;
        private Long customerId;
        private Long stationId;
        @Enumerated(EnumType.STRING) private OrderStatus status;
        private long total;
        private String paymentStatus; // simulated: PAID at creation, REFUNDED on cancellation
        private Long partnerId;
        @Embedded private Otp otp = new Otp();
        private LocalDateTime deliveredAt;
        private LocalDateTime createdAt;
        @Version private Long version;
    }

    @Entity(name = "OrderItem") @Table(name = "order_items") @Getter @Setter
    public static class OrderItem {
        @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
        private Long orderId;
        private Long productId;
        private int qty;
        private long price;
    }

    @Entity(name = "RefreshToken") @Table(name = "refresh_tokens") @Getter @Setter
    public static class RefreshToken {
        @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
        private Long userId;
        private String tokenHash;   // SHA-256 of the token; the raw token is never stored
        private String familyId;    // one login = one family; rotation keeps the family, replay revokes it
        private LocalDateTime expiresAt;
        private LocalDateTime usedAt;
        private boolean revoked;
        private LocalDateTime createdAt;
    }

    @Entity(name = "IdempotencyKey") @Table(name = "idempotency_keys") @Getter @Setter
    public static class IdempotencyKey {
        @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
        private Long userId;
        private String endpoint;
        private String idemKey;
        private String requestHash;
        private String status; // IN_PROGRESS | COMPLETED
        private String responseJson;
        private LocalDateTime createdAt;
    }

    @Entity(name = "StatusHistory") @Table(name = "status_history") @Getter @Setter
    public static class StatusHistory {
        @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
        private String entityType;
        private Long entityId;
        private String fromStatus;
        private String toStatus;
        private Long actorId;
        private String note;
        private LocalDateTime createdAt;
    }
}
