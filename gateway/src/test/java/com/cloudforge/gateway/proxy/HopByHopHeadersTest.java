package com.cloudforge.gateway.proxy;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HopByHopHeadersTest {

    @Test
    void shouldExcludeTheStandardHopByHopHeaders() {

        Set<String> excluded = HopByHopHeaders.excluded(null, Set.of());

        assertEquals(HopByHopHeaders.NAMES, excluded);
        for (String name : List.of("Connection", "KEEP-ALIVE", "Proxy-Authenticate", "Proxy-Authorization",
                "Proxy-Connection", "TE", "Trailer", "Transfer-Encoding", "Upgrade")) {
            assertTrue(HopByHopHeaders.isExcluded(name, excluded), name);
        }
        assertFalse(HopByHopHeaders.isExcluded("Content-Type", excluded));
    }

    @Test
    void shouldExcludeHeadersNominatedByConnection() {

        Set<String> excluded = HopByHopHeaders.excluded(
                List.of("close, X-Secret", " x-other ,,", "Keep-Alive"), Set.of());

        assertTrue(HopByHopHeaders.isExcluded("X-Secret", excluded));
        assertTrue(HopByHopHeaders.isExcluded("X-OTHER", excluded));
        assertTrue(HopByHopHeaders.isExcluded("close", excluded));
        assertFalse(excluded.contains(""));
    }

    @Test
    void shouldAddTheGivenNames() {

        Set<String> excluded = HopByHopHeaders.excluded(Arrays.asList("x-a", null), Set.of("host"));

        assertTrue(HopByHopHeaders.isExcluded("Host", excluded));
        assertTrue(HopByHopHeaders.isExcluded("X-A", excluded));
    }
}
