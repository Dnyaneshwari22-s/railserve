package com.railserve.entity;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** Enums grouped in one file; each status enum owns its allowed transitions. */
public final class Enums {
    private Enums() {}

    public enum Role { SUPER_ADMIN, STATION_ADMIN, SERVICE_PARTNER, KITCHEN_OR_STORE_ADMIN, PASSENGER }

    public enum LuggageCategory {
        SMALL(30), MEDIUM(50), HEAVY(80);
        public final long rate;
        LuggageCategory(long rate) { this.rate = rate; }
    }

    public enum BookingStatus {
        PENDING, ASSIGNED, ACCEPTED, IN_PROGRESS, COMPLETED, CANCELLED;

        public static final List<BookingStatus> ACTIVE = List.of(ASSIGNED, ACCEPTED, IN_PROGRESS);
        private static final Map<BookingStatus, Set<BookingStatus>> NEXT = Map.of(
            PENDING, Set.of(ASSIGNED, CANCELLED),
            ASSIGNED, Set.of(ASSIGNED, ACCEPTED, CANCELLED),      // ASSIGNED->ASSIGNED = reassignment
            ACCEPTED, Set.of(ASSIGNED, IN_PROGRESS, CANCELLED),
            IN_PROGRESS, Set.of(COMPLETED),
            COMPLETED, Set.of(),
            CANCELLED, Set.of());

        public boolean can(BookingStatus next) { return NEXT.get(this).contains(next); }
    }

    public enum OrderType { FOOD, GROCERY }

    public enum OrderStatus {
        PLACED, ACCEPTED, PREPARING, DISPATCHED, RECEIVED_AT_STATION, OUT_FOR_DELIVERY, DELIVERED, CANCELLED;

        private static final Map<OrderStatus, Set<OrderStatus>> NEXT = Map.of(
            PLACED, Set.of(ACCEPTED, CANCELLED),
            ACCEPTED, Set.of(PREPARING, DISPATCHED, CANCELLED),   // grocery skips PREPARING (checked in service)
            PREPARING, Set.of(DISPATCHED),
            DISPATCHED, Set.of(RECEIVED_AT_STATION),
            RECEIVED_AT_STATION, Set.of(OUT_FOR_DELIVERY),
            OUT_FOR_DELIVERY, Set.of(DELIVERED),
            DELIVERED, Set.of(),
            CANCELLED, Set.of());

        public boolean can(OrderStatus next) { return NEXT.get(this).contains(next); }
    }
}
