package com.railserve;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.railserve.entity.Entities.Booking;
import com.railserve.repository.Repositories.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Integration tests: full stack (security, controllers, services, H2 with the real Flyway schema). */
@SpringBootTest @AutoConfigureMockMvc
class RailServeIT {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper om;
    @Autowired BookingRepository bookings;
    @Autowired PartnerRepository partners;
    @Autowired UserRepository users;

    static final String PW = "Password@123", PASSENGER = "passenger@railserve.test", ADMIN = "admin.ndls@railserve.test",
        KITCHEN = "kitchen.ndls@railserve.test", COOLIE1 = "coolie1@railserve.test", COOLIE2 = "coolie2@railserve.test",
        DELIVERY = "delivery1@railserve.test";

    // ---- helpers ----
    JsonNode body(MvcResult r) throws Exception { return om.readTree(r.getResponse().getContentAsString()); }

    MvcResult call(MockHttpServletRequestBuilder b, String token, Object payload) throws Exception {
        if (token != null) b.header("Authorization", "Bearer " + token);
        if (payload != null) b.contentType(MediaType.APPLICATION_JSON).content(om.writeValueAsString(payload));
        return mvc.perform(b).andReturn();
    }
    MvcResult doPost(String url, String token, Object payload) throws Exception { return call(post(url), token, payload); }
    MvcResult doPatch(String url, String token, Object payload) throws Exception { return call(patch(url), token, payload); }

    String token(String email) throws Exception {
        return body(doPost("/api/auth/login", null, Map.of("email", email, "password", PW))).get("token").asText();
    }
    long partnerId(String email) { return partners.findByUserId(users.findByEmail(email).orElseThrow().getId()).orElseThrow().getId(); }

    Map<String, Object> bookingBody(String time) {
        return new HashMap<>(Map.of("pnr", "1234567890", "passengerName", "Test Pax", "trainNumber", "12345",
            "journeyDate", LocalDate.now().plusDays(1).toString(), "serviceTime", time, "fromStationId", 1, "toStationId", 2,
            "luggageQty", 2, "luggageCategory", "MEDIUM", "wheelchair", false));
    }
    long newBooking(String time) throws Exception {
        MvcResult r = doPost("/api/bookings", token(PASSENGER), bookingBody(time));
        assertEquals(201, r.getResponse().getStatus());
        return body(r).get("id").asLong();
    }
    int assign(long id, String partnerEmail) throws Exception {
        return doPost("/api/bookings/" + id + "/assign", token(ADMIN), Map.of("partnerId", partnerId(partnerEmail))).getResponse().getStatus();
    }
    long inProgress(String time) throws Exception {
        long id = newBooking(time);
        assertEquals(200, assign(id, COOLIE1));
        String t = token(COOLIE1);
        assertEquals(200, doPost("/api/bookings/" + id + "/accept", t, null).getResponse().getStatus());
        assertEquals(200, doPost("/api/bookings/" + id + "/start", t, null).getResponse().getStatus());
        return id;
    }
    String otp(long id) throws Exception { return body(doPost("/api/bookings/" + id + "/otp", token(PASSENGER), null)).get("otp").asText(); }

    // ---- 1-3 auth ----
    @Test void t01_loginSuccess() throws Exception { assertFalse(token(PASSENGER).isBlank()); }

    @Test void t02_loginInvalid() throws Exception {
        assertEquals(401, doPost("/api/auth/login", null, Map.of("email", PASSENGER, "password", "wrong")).getResponse().getStatus());
    }

    @Test void t03_passengerCannotUseAdminApi() throws Exception {
        assertEquals(403, doPost("/api/bookings/1/assign", token(PASSENGER), Map.of("partnerId", 1)).getResponse().getStatus());
        assertEquals(401, mvc.perform(get("/api/bookings")).andReturn().getResponse().getStatus());
    }

    // ---- 4-5 booking creation ----
    @Test void t04_createBooking() throws Exception {
        MvcResult r = doPost("/api/bookings", token(PASSENGER), bookingBody("04:00"));
        assertEquals(201, r.getResponse().getStatus());
        assertEquals("PENDING", body(r).get("status").asText());
        assertEquals(150, body(r).get("charge").asLong()); // 50 base + 2 x 50 (MEDIUM)
        assertTrue(body(r).get("bookingCode").asText().startsWith("RS-"));
    }

    @Test void t05_invalidBookingRejected() throws Exception {
        Map<String, Object> b = bookingBody("04:30");
        b.put("pnr", "abc"); b.remove("passengerName");
        assertEquals(400, doPost("/api/bookings", token(PASSENGER), b).getResponse().getStatus());
    }

    // ---- 6-7 allocation ----
    @Test void t06_manualAllocation() throws Exception {
        long id = newBooking("06:00");
        assertEquals(200, assign(id, COOLIE1));
        assertEquals("ASSIGNED", body(mvc.perform(get("/api/bookings/" + id).header("Authorization", "Bearer " + token(ADMIN))).andReturn()).get("status").asText());
    }

    @Test void t07_concurrentAllocationOfSamePartnerIsRejected() throws Exception {
        long a = newBooking("20:00"), b = newBooking("20:30"); // overlapping periods (60 min each)
        String adminToken = token(ADMIN);
        long pid = partnerId(COOLIE2);
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        List<Future<Integer>> results = new ArrayList<>();
        for (long id : new long[]{a, b})
            results.add(pool.submit(() -> {
                go.await();
                return doPost("/api/bookings/" + id + "/assign", adminToken, Map.of("partnerId", pid)).getResponse().getStatus();
            }));
        go.countDown();
        List<Integer> codes = new ArrayList<>();
        for (Future<Integer> f : results) codes.add(f.get(20, TimeUnit.SECONDS));
        pool.shutdown();
        Collections.sort(codes);
        assertEquals(List.of(200, 409), codes);
    }

    // ---- 8-10 OTP ----
    @Test void t08_expiredOtpRejected() throws Exception {
        long id = inProgress("08:00");
        String code = otp(id);
        Booking b = bookings.findById(id).orElseThrow();
        b.getOtp().setOtpExpiry(LocalDateTime.now().minusMinutes(1));
        bookings.save(b);
        MvcResult r = doPost("/api/bookings/" + id + "/verify-otp", token(COOLIE1), Map.of("otp", code));
        assertEquals(400, r.getResponse().getStatus());
        assertTrue(body(r).get("message").asText().contains("expired"));
    }

    @Test void t09_incorrectOtpRejected() throws Exception {
        long id = inProgress("10:00");
        String code = otp(id);
        String wrong = code.equals("000000") ? "111111" : "000000";
        assertEquals(400, doPost("/api/bookings/" + id + "/verify-otp", token(COOLIE1), Map.of("otp", wrong)).getResponse().getStatus());
    }

    @Test void t10_usedOtpCannotBeReused() throws Exception {
        long id = inProgress("12:00");
        String code = otp(id);
        String t = token(COOLIE1);
        MvcResult ok = doPost("/api/bookings/" + id + "/verify-otp", t, Map.of("otp", code));
        assertEquals(200, ok.getResponse().getStatus());
        assertEquals("COMPLETED", body(ok).get("status").asText());
        assertNotNull(body(ok).get("completedAt").asText());
        assertEquals(409, doPost("/api/bookings/" + id + "/verify-otp", t, Map.of("otp", code)).getResponse().getStatus());
    }

    // ---- 11-12 lifecycle ----
    @Test void t11_invalidTransitionRejected() throws Exception {
        long id = newBooking("14:00");
        assertEquals(200, doPost("/api/bookings/" + id + "/cancel", token(PASSENGER), null).getResponse().getStatus());
        assertEquals(409, assign(id, COOLIE1)); // CANCELLED -> ASSIGNED is not allowed
    }

    @Test void t12_cancelledBookingCannotBeCompleted() throws Exception {
        long id = newBooking("16:00");
        assertEquals(200, assign(id, COOLIE1));
        String t = token(COOLIE1);
        doPost("/api/bookings/" + id + "/accept", t, null);
        assertEquals(200, doPost("/api/bookings/" + id + "/cancel", token(PASSENGER), null).getResponse().getStatus());
        assertEquals(409, doPost("/api/bookings/" + id + "/verify-otp", t, Map.of("otp", "123456")).getResponse().getStatus());
    }

    // ---- 13-14 orders ----
    private void runOrder(String path, long productId, boolean food) throws Exception {
        String pax = token(PASSENGER), kitchen = token(KITCHEN), admin = token(ADMIN), courier = token(DELIVERY);
        MvcResult r = doPost(path, pax, Map.of("stationId", 1, "items", List.of(Map.of("productId", productId, "qty", 2))));
        assertEquals(201, r.getResponse().getStatus());
        long id = body(r).get("id").asLong();
        String url = "/api/orders/" + id;
        assertEquals(403, doPatch(url + "/status", pax, Map.of("status", "ACCEPTED")).getResponse().getStatus()); // passenger cannot
        assertEquals(200, doPatch(url + "/status", kitchen, Map.of("status", "ACCEPTED")).getResponse().getStatus());
        if (food) assertEquals(200, doPatch(url + "/status", kitchen, Map.of("status", "PREPARING")).getResponse().getStatus());
        else assertEquals(409, doPatch(url + "/status", kitchen, Map.of("status", "PREPARING")).getResponse().getStatus());
        assertEquals(200, doPatch(url + "/status", kitchen, Map.of("status", "DISPATCHED")).getResponse().getStatus());
        assertEquals(200, doPatch(url + "/status", admin, Map.of("status", "RECEIVED_AT_STATION")).getResponse().getStatus());
        assertEquals(409, doPatch(url + "/status", admin, Map.of("status", "OUT_FOR_DELIVERY")).getResponse().getStatus()); // no partner yet
        assertEquals(200, doPost(url + "/assign", admin, Map.of("partnerId", partnerId(DELIVERY))).getResponse().getStatus());
        assertEquals(200, doPatch(url + "/status", admin, Map.of("status", "OUT_FOR_DELIVERY")).getResponse().getStatus());
        String code = body(doPost(url + "/otp", pax, null)).get("otp").asText();
        MvcResult done = doPost(url + "/verify-otp", courier, Map.of("otp", code));
        assertEquals("DELIVERED", body(done).get("status").asText());
    }

    @Test void t13_foodOrderWorkflow() throws Exception { runOrder("/api/food/orders", 1, true); }
    @Test void t14_groceryOrderWorkflow() throws Exception { runOrder("/api/grocery/orders", 5, false); }
}
