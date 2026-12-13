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
import java.util.*;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Food and grocery share one lifecycle engine; the order type only changes a few rules. */
@Service @RequiredArgsConstructor
public class OrderService {
    /** Which statuses each role may set via PATCH. DELIVERED is only reachable through OTP verification. */
    private static final Map<Role, Set<OrderStatus>> ALLOWED = Map.of(
        Role.KITCHEN_OR_STORE_ADMIN, Set.of(OrderStatus.ACCEPTED, OrderStatus.PREPARING, OrderStatus.DISPATCHED, OrderStatus.CANCELLED),
        Role.STATION_ADMIN, Set.of(OrderStatus.RECEIVED_AT_STATION, OrderStatus.OUT_FOR_DELIVERY),
        Role.SUPER_ADMIN, EnumSet.complementOf(EnumSet.of(OrderStatus.DELIVERED)));

    private final OrderRepository orders;
    private final OrderItemRepository items;
    private final ProductRepository products;
    private final PartnerRepository partners;
    private final StationRepository stations;
    private final StatusHistoryRepository history;
    private final Lookup lookup;
    private final AuditService audit;
    private final OtpService otps;

    @CacheEvict(cacheNames = "products", allEntries = true) // stock changed: drop the cached catalogue
    @Transactional
    public OrderDto create(Long uid, OrderType type, OrderRequest r) {
        if (!stations.existsById(r.stationId())) throw bad("Unknown station");
        var o = new Order();
        o.setType(type); o.setCustomerId(uid); o.setStationId(r.stationId());
        o.setStatus(OrderStatus.PLACED); o.setPaymentStatus("PAID"); o.setCreatedAt(LocalDateTime.now());
        o = orders.save(o);
        long total = 0;
        List<OrderItem> saved = new ArrayList<>();
        for (ItemRequest i : r.items()) {
            Product p = products.findById(i.productId()).orElseThrow(() -> bad("Unknown product " + i.productId()));
            if (p.getType() != type) throw bad(p.getName() + " is not a " + type + " item");
            if (products.decrementStock(p.getId(), i.qty()) == 0) throw conflict("Insufficient stock for " + p.getName());
            var oi = new OrderItem();
            oi.setOrderId(o.getId()); oi.setProductId(p.getId()); oi.setQty(i.qty()); oi.setPrice(p.getPrice());
            saved.add(items.save(oi));
            total += p.getPrice() * i.qty();
        }
        o.setTotal(total);
        audit.log("ORDER", o.getId(), null, "PLACED", uid, type + " order created");
        return OrderDto.of(o, saved);
    }

    @Transactional(readOnly = true)
    public Page<OrderDto> list(Long uid, OrderType type, OrderStatus status, Pageable pg) {
        User u = lookup.user(uid);
        Long partnerId = u.getRole() == Role.SERVICE_PARTNER ? lookup.partnerOf(u).getId() : null;
        Specification<Order> spec = (r, q, cb) -> {
            List<Predicate> p = new ArrayList<>();
            if (type != null) p.add(cb.equal(r.get("type"), type));
            if (status != null) p.add(cb.equal(r.get("status"), status));
            if (u.getRole() == Role.STATION_ADMIN || u.getRole() == Role.KITCHEN_OR_STORE_ADMIN) p.add(cb.equal(r.get("stationId"), u.getStationId()));
            if (u.getRole() == Role.PASSENGER) p.add(cb.equal(r.get("customerId"), u.getId()));
            if (partnerId != null) p.add(cb.equal(r.get("partnerId"), partnerId));
            return cb.and(p.toArray(new Predicate[0]));
        };
        Page<Order> page = orders.findAll(spec, pg);
        if (page.isEmpty()) return page.map(o -> OrderDto.of(o, List.of()));
        // one query for the items of the whole page (was one query per order: the classic N+1)
        Map<Long, List<OrderItem>> byOrder = items.findByOrderIdIn(page.getContent().stream().map(Order::getId).toList())
            .stream().collect(Collectors.groupingBy(OrderItem::getOrderId));
        return page.map(o -> OrderDto.of(o, byOrder.getOrDefault(o.getId(), List.of())));
    }

    @Transactional(readOnly = true)
    public OrderDto get(Long id, Long uid) {
        Order o = load(id, lookup.user(uid));
        return OrderDto.of(o, items.findByOrderId(id));
    }

    @Transactional(readOnly = true)
    public List<StatusHistory> history(Long id, Long uid) {
        load(id, lookup.user(uid));
        return history.findByEntityTypeAndEntityIdOrderByIdAsc("ORDER", id);
    }

    @CacheEvict(cacheNames = "products", allEntries = true) // stock changed: drop the cached catalogue
    @Transactional
    public OrderDto updateStatus(Long id, OrderStatus to, Long uid) {
        User u = lookup.user(uid);
        Order o = load(id, u);
        if (!ALLOWED.getOrDefault(u.getRole(), Set.of()).contains(to)) throw forbidden("Your role cannot set status " + to);
        if (o.getType() == OrderType.GROCERY && to == OrderStatus.PREPARING) throw conflict("Grocery orders have no PREPARING step");
        if (o.getType() == OrderType.FOOD && to == OrderStatus.DISPATCHED && o.getStatus() != OrderStatus.PREPARING)
            throw conflict("Food must be PREPARING before DISPATCHED");
        if (to == OrderStatus.OUT_FOR_DELIVERY && o.getPartnerId() == null) throw conflict("Assign a delivery partner first");
        move(o, to, uid);
        return OrderDto.of(o, items.findByOrderId(id));
    }

    /** Station admins are pinned to their own station: the requested stationId is ignored for them. */
    @Transactional(readOnly = true)
    public List<Partner> deliveryPartners(Long uid, Long stationId) {
        User u = lookup.user(uid);
        Long st = u.getRole() == Role.STATION_ADMIN ? u.getStationId() : stationId;
        if (st == null) throw bad("stationId is required");
        return partners.findByStationIdAndTypeAndAvailableTrue(st, "DELIVERY");
    }

    /** Repeated or concurrent cancels are safe: the second one fails the transition check (or the @Version check) and restores nothing. */
    @CacheEvict(cacheNames = "products", allEntries = true) // stock changed: drop the cached catalogue
    @Transactional
    public OrderDto cancel(Long id, Long uid) {
        Order o = load(id, lookup.user(uid));
        move(o, OrderStatus.CANCELLED, uid);
        return OrderDto.of(o, items.findByOrderId(id));
    }

    /** Same pattern as coolie allocation: lock the partner row, then allow only one active delivery per partner. */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public OrderDto assign(Long id, Long partnerId, Long uid) {
        Order o = load(id, lookup.user(uid));
        if (o.getStatus() != OrderStatus.RECEIVED_AT_STATION) throw conflict("Order must be RECEIVED_AT_STATION to assign a partner");
        if (o.getPartnerId() != null) throw conflict("Order already has a delivery partner");
        Partner p = partners.lockById(partnerId).orElseThrow(() -> notFound("Partner not found"));
        if (!p.isAvailable() || !"DELIVERY".equals(p.getType()) || !p.getStationId().equals(o.getStationId()))
            throw bad("Partner is not an available delivery partner at this station");
        if (orders.existsByPartnerIdAndStatusIn(p.getId(), List.of(OrderStatus.RECEIVED_AT_STATION, OrderStatus.OUT_FOR_DELIVERY)))
            throw conflict("Delivery partner already has an active delivery");
        o.setPartnerId(p.getId());
        audit.log("ORDER", id, o.getStatus().name(), o.getStatus().name(), uid, "delivery partner " + partnerId + " assigned");
        return OrderDto.of(o, items.findByOrderId(id));
    }

    @Transactional
    public OtpResponse issueOtp(Long id, Long uid) {
        Order o = load(id, lookup.user(uid));
        if (o.getStatus() != OrderStatus.OUT_FOR_DELIVERY) throw conflict("OTP can only be issued while OUT_FOR_DELIVERY");
        String code = otps.issue(o.getOtp());
        return new OtpResponse(code, otps.expiry(o.getOtp()));
    }

    @Transactional(noRollbackFor = ApiException.class)
    public OrderDto verifyOtp(Long id, String code, Long uid) {
        Order o = load(id, lookup.user(uid));
        if (o.getStatus() != OrderStatus.OUT_FOR_DELIVERY) throw conflict("Order is " + o.getStatus() + "; cannot complete delivery");
        otps.verify(o.getOtp(), code);
        move(o, OrderStatus.DELIVERED, uid);
        o.setDeliveredAt(LocalDateTime.now());
        return OrderDto.of(o, items.findByOrderId(id));
    }

    private void move(Order o, OrderStatus to, Long actor) {
        if (!o.getStatus().can(to)) throw conflict("Invalid transition " + o.getStatus() + " -> " + to);
        audit.log("ORDER", o.getId(), o.getStatus().name(), to.name(), actor, null);
        o.setStatus(to);
        if (to == OrderStatus.CANCELLED) { // stock, order and payment record change in the same transaction
            for (OrderItem i : items.findByOrderId(o.getId())) products.incrementStock(i.getProductId(), i.getQty());
            o.setPaymentStatus("REFUNDED");
        }
    }

    private Order load(Long id, User u) {
        Order o = orders.findById(id).orElseThrow(() -> notFound("Order not found"));
        boolean ok = switch (u.getRole()) {
            case SUPER_ADMIN -> true;
            case PASSENGER -> o.getCustomerId().equals(u.getId());
            case STATION_ADMIN, KITCHEN_OR_STORE_ADMIN -> o.getStationId().equals(u.getStationId());
            case SERVICE_PARTNER -> lookup.partnerOf(u).getId().equals(o.getPartnerId());
        };
        if (!ok) throw forbidden("You cannot access this order");
        return o;
    }
}
