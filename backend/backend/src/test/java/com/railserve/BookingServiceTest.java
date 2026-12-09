package com.railserve;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.railserve.entity.Entities.*;
import com.railserve.entity.Enums.*;
import com.railserve.exception.GlobalExceptionHandler.ApiException;
import com.railserve.repository.Repositories.*;
import com.railserve.service.BookingService;
import com.railserve.service.Support.*;
import java.time.LocalDateTime;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** Unit tests: one class in isolation, collaborators mocked (no Spring, no DB). */
@ExtendWith(MockitoExtension.class)
class BookingServiceTest {
    @Mock BookingRepository bookings;
    @Mock PartnerRepository partners;
    @Mock StationRepository stations;
    @Mock StatusHistoryRepository history;
    @Mock Lookup lookup;
    @Mock AuditService audit;
    @Mock OtpService otps;
    @InjectMocks BookingService service;

    @Test
    void assignRejectsOverlappingPartner() {
        var admin = new User(); admin.setId(1L); admin.setRole(Role.SUPER_ADMIN);
        var b = new Booking();
        b.setId(10L); b.setStatus(BookingStatus.PENDING); b.setFromStationId(1L);
        b.setServiceStart(LocalDateTime.now()); b.setServiceEnd(LocalDateTime.now().plusHours(1));
        var p = new Partner(); p.setId(5L); p.setStationId(1L); p.setType("COOLIE"); p.setAvailable(true);
        when(lookup.user(1L)).thenReturn(admin);
        when(bookings.findById(10L)).thenReturn(Optional.of(b));
        when(partners.lockById(5L)).thenReturn(Optional.of(p));
        when(bookings.overlaps(eq(5L), any(), any(), any(), eq(10L))).thenReturn(true);

        var ex = assertThrows(ApiException.class, () -> service.assign(10L, 5L, 1L, false));
        assertEquals(409, ex.getStatus().value());
        assertNull(b.getPartnerId());
    }

    @Test
    void statusMachineAllowsOnlyValidMoves() {
        assertTrue(BookingStatus.PENDING.can(BookingStatus.ASSIGNED));
        assertFalse(BookingStatus.PENDING.can(BookingStatus.COMPLETED));
        assertFalse(BookingStatus.COMPLETED.can(BookingStatus.CANCELLED));
        assertFalse(BookingStatus.CANCELLED.can(BookingStatus.ASSIGNED));
    }

    @Test
    void estimateCharge() { assertEquals(390, BookingService.estimate(3, LuggageCategory.HEAVY, true)); } // 50 + 3*80 + 100
}
