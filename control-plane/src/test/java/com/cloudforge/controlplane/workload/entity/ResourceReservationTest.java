package com.cloudforge.controlplane.workload.entity;

import com.cloudforge.common.workload.ResourceLimits;
import com.cloudforge.controlplane.workload.domain.ReservationStatus;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ResourceReservationTest {

    private static final Instant NOW =
            Instant.parse("2026-12-14T10:00:00Z");

    @Test
    void shouldStartActive() {

        ResourceReservation reservation = reservation();

        assertEquals(
                ReservationStatus.ACTIVE,
                reservation.getStatus()
        );
        assertEquals(NOW, reservation.getReservedAt());
        assertNull(reservation.getReleasedAt());
    }

    @Test
    void shouldReleaseExactlyOnce() {

        ResourceReservation reservation = reservation();

        assertTrue(reservation.release(NOW.plusSeconds(60)));
        assertFalse(reservation.release(NOW.plusSeconds(90)));

        assertEquals(
                ReservationStatus.RELEASED,
                reservation.getStatus()
        );
        assertEquals(
                NOW.plusSeconds(60),
                reservation.getReleasedAt()
        );
    }

    @Test
    void shouldRejectReleaseBeforeReservation() {

        ResourceReservation reservation = reservation();

        assertThrows(
                IllegalArgumentException.class,
                () -> reservation.release(NOW.minusMillis(1))
        );

        assertEquals(
                ReservationStatus.ACTIVE,
                reservation.getStatus()
        );
    }

    private static ResourceReservation reservation() {
        return new ResourceReservation(
                UUID.randomUUID(),
                UUID.randomUUID(),
                new ResourceLimits(250, 64),
                18080,
                NOW
        );
    }
}
