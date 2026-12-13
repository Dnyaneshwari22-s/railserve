package com.railserve.repository;

import com.railserve.entity.Entities.*;
import com.railserve.entity.Enums.*;
import jakarta.persistence.LockModeType;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

/** All Spring Data repositories in one file (each is an interface). */
public final class Repositories {
    private Repositories() {}

    public interface StationRepository extends JpaRepository<Station, Long> {
        Optional<Station> findByCode(String code);
    }

    public interface UserRepository extends JpaRepository<User, Long> {
        Optional<User> findByEmail(String email);

        /** Row lock: concurrent login attempts for one account are counted exactly. */
        @Lock(LockModeType.PESSIMISTIC_WRITE)
        @Query("select u from User u where u.email = :email")
        Optional<User> lockByEmail(@Param("email") String email);

        @Query("select u.tokenVersion from User u where u.id = :id")
        Optional<Integer> tokenVersion(@Param("id") Long id);

        @Modifying
        @Query("update User u set u.tokenVersion = u.tokenVersion + 1 where u.id = :id")
        void bumpTokenVersion(@Param("id") Long id);
    }

    public interface PartnerRepository extends JpaRepository<Partner, Long> {
        Optional<Partner> findByUserId(Long userId);
        List<Partner> findByStationIdIn(Collection<Long> stationIds);
        List<Partner> findByStationIdAndTypeAndAvailableTrue(Long stationId, String type);

        /** Row lock: concurrent allocations for the same partner are serialised here. */
        @Lock(LockModeType.PESSIMISTIC_WRITE)
        @Query("select p from Partner p where p.id = :id")
        Optional<Partner> lockById(@Param("id") Long id);
    }

    public interface BookingRepository extends JpaRepository<Booking, Long>, JpaSpecificationExecutor<Booking> {
        @Query("select count(b) > 0 from Booking b where b.partnerId = :pid and b.status in :active "
             + "and b.serviceStart < :end and b.serviceEnd > :start and b.id <> :self")
        boolean overlaps(@Param("pid") Long pid, @Param("active") Collection<BookingStatus> active,
                         @Param("start") LocalDateTime start, @Param("end") LocalDateTime end, @Param("self") Long self);

        /** One query for "which of these partners are busy" (replaces one EXISTS query per partner). */
        @Query("select distinct b.partnerId from Booking b where b.status in :active and b.partnerId in :ids")
        List<Long> busyPartnerIds(@Param("ids") Collection<Long> partnerIds, @Param("active") Collection<BookingStatus> active);

        @Query("select b.status, count(b), coalesce(sum(b.charge), 0) from Booking b "
             + "where b.fromStationId in :ids group by b.status")
        List<Object[]> stats(@Param("ids") Collection<Long> stationIds);

        @Query("select b.fromStationId, count(b) from Booking b where b.fromStationId in :ids group by b.fromStationId")
        List<Object[]> countByStation(@Param("ids") Collection<Long> stationIds);
    }

    public interface ProductRepository extends JpaRepository<Product, Long> {
        List<Product> findByType(OrderType type);

        /** Atomic stock decrement; returns 0 when stock is insufficient (no overselling). */
        @Modifying
        @Query("update Product p set p.stock = p.stock - :q where p.id = :id and p.stock >= :q")
        int decrementStock(@Param("id") Long id, @Param("q") int qty);

        /** Gives stock back when an order is cancelled (runs in the same transaction as the cancellation). */
        @Modifying
        @Query("update Product p set p.stock = p.stock + :q where p.id = :id")
        int incrementStock(@Param("id") Long id, @Param("q") int qty);
    }

    public interface OrderRepository extends JpaRepository<Order, Long>, JpaSpecificationExecutor<Order> {
        boolean existsByPartnerIdAndStatusIn(Long partnerId, Collection<OrderStatus> statuses);

        @Query("select o.status, count(o), coalesce(sum(o.total), 0) from RsOrder o "
             + "where o.stationId in :ids group by o.status")
        List<Object[]> stats(@Param("ids") Collection<Long> stationIds);
    }

    public interface OrderItemRepository extends JpaRepository<OrderItem, Long> {
        List<OrderItem> findByOrderId(Long orderId);
        List<OrderItem> findByOrderIdIn(Collection<Long> orderIds);
    }

    public interface RefreshTokenRepository extends JpaRepository<RefreshToken, Long> {
        Optional<RefreshToken> findByTokenHash(String hash);

        /** Atomic claim: returns 1 for exactly one caller; 0 means the token was already used (replay or race). */
        @Modifying
        @Query("update RefreshToken t set t.usedAt = :now where t.id = :id and t.usedAt is null")
        int markUsed(@Param("id") Long id, @Param("now") LocalDateTime now);

        @Modifying
        @Query("update RefreshToken t set t.revoked = true where t.familyId = :family")
        int revokeFamily(@Param("family") String family);

        @Modifying
        @Query("update RefreshToken t set t.revoked = true where t.userId = :uid")
        int revokeAllForUser(@Param("uid") Long uid);

        void deleteByExpiresAtBefore(LocalDateTime cutoff);
    }

    public interface IdempotencyRepository extends JpaRepository<IdempotencyKey, Long> {
        Optional<IdempotencyKey> findByUserIdAndEndpointAndIdemKey(Long userId, String endpoint, String key);
        void deleteByCreatedAtBefore(LocalDateTime cutoff);
    }

    public interface StatusHistoryRepository extends JpaRepository<StatusHistory, Long> {
        List<StatusHistory> findByEntityTypeAndEntityIdOrderByIdAsc(String type, Long id);
    }
}
