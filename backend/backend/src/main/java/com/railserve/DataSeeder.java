package com.railserve;

import com.railserve.entity.Entities.*;
import com.railserve.entity.Enums.Role;
import com.railserve.repository.Repositories.*;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/** Demo accounts (all share the SEED_PASSWORD env value). Stations/products come from Flyway V2. */
@Component @RequiredArgsConstructor
public class DataSeeder implements CommandLineRunner {
    private final UserRepository users;
    private final StationRepository stations;
    private final PartnerRepository partners;
    private final PasswordEncoder enc;
    @Value("${railserve.seed-password:}") private String password;

    @Override
    public void run(String... args) {
        if (password.isBlank() || users.count() > 0) return; // no SEED_PASSWORD configured => no demo accounts
        Long ndls = stations.findByCode("NDLS").orElseThrow().getId();
        Long bct = stations.findByCode("BCT").orElseThrow().getId();
        user("Super Admin", "super@railserve.test", Role.SUPER_ADMIN, null);
        user("NDLS Admin", "admin.ndls@railserve.test", Role.STATION_ADMIN, ndls);
        user("BCT Admin", "admin.bct@railserve.test", Role.STATION_ADMIN, bct);
        user("NDLS Kitchen", "kitchen.ndls@railserve.test", Role.KITCHEN_OR_STORE_ADMIN, ndls);
        user("Demo Passenger", "passenger@railserve.test", Role.PASSENGER, null);
        partner("Ramesh (Coolie)", "coolie1@railserve.test", ndls, "COOLIE");
        partner("Suresh (Coolie)", "coolie2@railserve.test", ndls, "COOLIE");
        partner("Dinesh (Delivery)", "delivery1@railserve.test", ndls, "DELIVERY");
        partner("Mahesh (Coolie)", "coolie3@railserve.test", bct, "COOLIE");
    }

    private User user(String name, String email, Role role, Long stationId) {
        var u = new User();
        u.setName(name); u.setEmail(email); u.setRole(role); u.setStationId(stationId); u.setPasswordHash(enc.encode(password));
        return users.save(u);
    }

    private void partner(String name, String email, Long stationId, String type) {
        User u = user(name, email, Role.SERVICE_PARTNER, stationId);
        var p = new Partner();
        p.setUserId(u.getId()); p.setStationId(stationId); p.setName(name); p.setType(type);
        partners.save(p);
    }
}
