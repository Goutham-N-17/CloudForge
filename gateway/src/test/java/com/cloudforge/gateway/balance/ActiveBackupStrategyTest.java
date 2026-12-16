package com.cloudforge.gateway.balance;

import com.cloudforge.gateway.backend.Backend;
import com.cloudforge.gateway.backend.BackendRegistry;
import com.cloudforge.gateway.backend.RouteTable;
import com.cloudforge.gateway.proxy.BackendSelector;
import com.cloudforge.gateway.route.RouteKey;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ActiveBackupStrategyTest {

    private static final Instant T0 = Instant.parse("2026-12-16T10:00:00Z");
    private static final RouteKey WEB = new RouteKey("demo", "web");

    private final Backend primary = backend(0);
    private final Backend firstBackup = backend(1);
    private final Backend secondBackup = backend(2);
    private final Set<Backend> down = ConcurrentHashMap.newKeySet();
    private final BackendRegistry registry = new BackendRegistry();
    private final LoadBalancer balancer =
            new LoadBalancer(registry, backend -> !down.contains(backend), new ActiveBackupStrategy());

    ActiveBackupStrategyTest() {
        registry.replace(new RouteTable(T0, Map.of(WEB, List.of(secondBackup, primary, firstBackup))));
    }

    @Test
    void shouldSendEveryRequestToAHealthyPrimary() {

        for (int i = 0; i < 5; i++) {
            assertEquals(primary, selected());
        }
    }

    @Test
    void shouldUseTheFirstBackupWhenThePrimaryFails() {

        down.add(primary);

        assertEquals(firstBackup, selected());
        assertEquals(firstBackup, selected());
    }

    @Test
    void shouldUseTheNextBackupWhenTheFirstBackupFailsToo() {

        down.add(primary);
        down.add(firstBackup);

        assertEquals(secondBackup, selected());
    }

    @Test
    void shouldStayOnThePrimaryWhenOnlyABackupFails() {

        down.add(firstBackup);

        assertEquals(primary, selected());
    }

    @Test
    void shouldReturnToThePrimaryOnceItRecovers() {

        down.add(primary);
        assertEquals(firstBackup, selected());

        down.remove(primary);
        assertEquals(primary, selected());
    }

    @Test
    void shouldAnswerNoHealthyBackendWhenEveryBackendFails() {

        down.addAll(List.of(primary, firstBackup, secondBackup));

        assertSame(BackendSelector.Selection.NO_HEALTHY_BACKEND, balancer.select(WEB));
    }

    @Test
    void shouldPreferTheLowerIdentifierWhenTwoDeploymentsShareACreationTime() {

        Backend a = new Backend(UUID.fromString("00000000-0000-0000-0000-000000000001"), 18091, T0);
        Backend b = new Backend(UUID.fromString("00000000-0000-0000-0000-000000000002"), 18092, T0);

        registry.replace(new RouteTable(T0.plusSeconds(1), Map.of(WEB, List.of(b, a))));

        assertEquals(a, selected());
    }

    @Test
    void shouldPromoteTheBackupWhenThePrimaryIsRemoved() {

        registry.replace(new RouteTable(T0.plusSeconds(1), Map.of(WEB, List.of(firstBackup, secondBackup))));

        assertEquals(firstBackup, selected());
    }

    @Test
    void shouldGiveConcurrentRequestsTheSameBackend() throws Exception {

        down.add(primary);

        Set<Backend> chosen = ConcurrentHashMap.newKeySet();
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService threads = Executors.newFixedThreadPool(4);

        try {
            List<Future<?>> futures = new ArrayList<>();

            for (int t = 0; t < 4; t++) {
                futures.add(threads.submit(() -> {
                    start.await();
                    for (int i = 0; i < 1_000; i++) {
                        chosen.add(selected());
                    }
                    return null;
                }));
            }

            start.countDown();

            for (Future<?> future : futures) {
                future.get(30, TimeUnit.SECONDS);
            }
        } finally {
            threads.shutdownNow();
        }

        assertEquals(Set.of(firstBackup), chosen);
    }

    @Test
    void shouldRefuseAnEmptyCandidateList() {
        assertThrows(IllegalArgumentException.class, () -> new ActiveBackupStrategy().choose(WEB, List.of()));
    }

    private Backend selected() {
        return ((BackendSelector.Selected) balancer.select(WEB)).backend();
    }

    private static Backend backend(int index) {
        return new Backend(UUID.randomUUID(), 18081 + index, T0.plusSeconds(index));
    }
}
