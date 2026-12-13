package com.railserve.dto;

import com.railserve.entity.Entities.*;
import com.railserve.entity.Enums.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

/** Request/response records. Entities are never exposed directly (OTP hashes stay server-side). */
public final class Dtos {
    private Dtos() {}

    public record RegisterRequest(@NotBlank String name, @Email @NotBlank String email, @Size(min = 8, max = 72) String password) {}
    public record LoginRequest(@NotBlank String email, @NotBlank String password) {}
    public record AuthResponse(String token, String refreshToken, String role, String name, Long userId, Long stationId) {}
    public record RefreshRequest(@NotBlank String refreshToken) {}

    public record BookingRequest(
        @Pattern(regexp = "\\d{10}", message = "must be a 10-digit dummy PNR") String pnr,
        @NotBlank String passengerName,
        @Pattern(regexp = "\\d{5}", message = "must be a 5-digit train number") String trainNumber,
        @NotNull @FutureOrPresent LocalDate journeyDate,
        @NotNull LocalTime serviceTime,
        @NotNull Long fromStationId,
        @NotNull Long toStationId,
        @Min(1) @Max(20) int luggageQty,
        @NotNull LuggageCategory luggageCategory,
        boolean wheelchair) {}

    public record BookingDto(Long id, String bookingCode, String pnr, String passengerName, String trainNumber, LocalDate journeyDate,
                             Long fromStationId, Long toStationId, int luggageQty, LuggageCategory luggageCategory, boolean wheelchair,
                             long charge, BookingStatus status, Long partnerId, LocalDateTime serviceStart, LocalDateTime serviceEnd,
                             LocalDateTime completedAt, String paymentStatus) {
        public static BookingDto of(Booking b) {
            return new BookingDto(b.getId(), b.getBookingCode(), b.getPnr(), b.getPassengerName(), b.getTrainNumber(), b.getJourneyDate(),
                b.getFromStationId(), b.getToStationId(), b.getLuggageQty(), b.getLuggageCategory(), b.isWheelchair(), b.getCharge(),
                b.getStatus(), b.getPartnerId(), b.getServiceStart(), b.getServiceEnd(), b.getCompletedAt(), b.getPaymentStatus());
        }
    }

    public record AssignRequest(@NotNull Long partnerId) {}
    public record OtpRequest(@NotBlank @Pattern(regexp = "\\d{6}", message = "must be 6 digits") String otp) {}
    public record OtpResponse(String otp, LocalDateTime expiresAt) {}
    public record PartnerDto(Long id, String name, Long stationId, String type, boolean busy) {}

    public record ItemRequest(@NotNull Long productId, @Min(1) @Max(50) int qty) {}
    public record OrderRequest(@NotNull Long stationId, @NotEmpty @Valid List<ItemRequest> items) {}
    public record StatusRequest(@NotNull OrderStatus status) {}
    public record OrderDto(Long id, OrderType type, OrderStatus status, long total, Long customerId, Long stationId, Long partnerId,
                           LocalDateTime createdAt, LocalDateTime deliveredAt, String paymentStatus, List<OrderItem> items) {
        public static OrderDto of(Order o, List<OrderItem> items) {
            return new OrderDto(o.getId(), o.getType(), o.getStatus(), o.getTotal(), o.getCustomerId(), o.getStationId(),
                o.getPartnerId(), o.getCreatedAt(), o.getDeliveredAt(), o.getPaymentStatus(), items);
        }
    }
}
