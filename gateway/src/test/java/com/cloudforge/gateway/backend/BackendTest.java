package com.cloudforge.gateway.backend;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class BackendTest {

    private static final UUID DEPLOYMENT = UUID.fromString("6f0c2a54-8d1e-4c8a-9a51-3f4b2d7e9c10");

    @Test
    void shouldAlwaysUseTheLoopbackAddress() {
        assertEquals("127.0.0.1:18080", new Backend(DEPLOYMENT, 18080).authority());
    }

    @Test
    void shouldAcceptThePortBounds() {
        assertEquals("127.0.0.1:1", new Backend(DEPLOYMENT, 1).authority());
        assertEquals("127.0.0.1:65535", new Backend(DEPLOYMENT, 65535).authority());
    }

    @Test
    void shouldRejectInvalidBackends() {
        assertThrows(NullPointerException.class, () -> new Backend(null, 18080));
        assertThrows(IllegalArgumentException.class, () -> new Backend(DEPLOYMENT, 0));
        assertThrows(IllegalArgumentException.class, () -> new Backend(DEPLOYMENT, 65536));
        assertThrows(IllegalArgumentException.class, () -> new Backend(DEPLOYMENT, -1));
    }
}
