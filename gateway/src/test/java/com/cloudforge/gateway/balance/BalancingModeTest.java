package com.cloudforge.gateway.balance;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class BalancingModeTest {

    @Test
    void shouldReadConfiguredModes() {

        assertEquals(BalancingMode.ROUND_ROBIN, BalancingMode.fromConfig("round-robin"));
        assertEquals(BalancingMode.ACTIVE_BACKUP, BalancingMode.fromConfig(" Active-Backup "));
    }

    @Test
    void shouldRefuseOtherModesWithoutEchoingThem() {

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> BalancingMode.fromConfig("random-secret"));

        assertEquals("Balancing mode must be round-robin or active-backup", error.getMessage());
        assertThrows(IllegalArgumentException.class, () -> BalancingMode.fromConfig(null));
        assertThrows(IllegalArgumentException.class, () -> BalancingMode.fromConfig(""));
    }

    @Test
    void shouldCreateAFreshStrategyEachTime() {

        assertInstanceOf(RoundRobinStrategy.class, BalancingMode.ROUND_ROBIN.newStrategy());
        assertInstanceOf(ActiveBackupStrategy.class, BalancingMode.ACTIVE_BACKUP.newStrategy());
        assertNotSame(BalancingMode.ROUND_ROBIN.newStrategy(), BalancingMode.ROUND_ROBIN.newStrategy());
    }
}
