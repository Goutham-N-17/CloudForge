package com.cloudforge.broker.http;

import com.cloudforge.broker.model.ResourceName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Timeout(value = 60, unit = TimeUnit.SECONDS)
class FetchSharesTest {

    private static final ResourceName BILLING = new ResourceName("billing");
    private static final ResourceName SHIPPING = new ResourceName("shipping");
    private static final ResourceName AUDIT = new ResourceName("audit");

    @ParameterizedTest
    @CsvSource({"1,1,1", "2,1,1", "3,1,1", "4,2,1", "8,4,2", "64,32,16", "1024,512,256"})
    void shouldLeaveHalfOfThePermitsAndHalfOfTheShare(int permits, int all, int perClient) {

        FetchShares shares = new FetchShares(permits);

        assertEquals(all, shares.all());
        assertEquals(perClient, shares.perClient());
    }

    @Test
    void shouldBoundTheFetchesOfOneClient() {

        FetchShares shares = new FetchShares(8);

        assertTrue(shares.tryAcquire(BILLING));
        assertTrue(shares.tryAcquire(BILLING));
        assertFalse(shares.tryAcquire(BILLING));
        assertTrue(shares.tryAcquire(SHIPPING));

        shares.release(BILLING);

        assertTrue(shares.tryAcquire(BILLING));
        assertFalse(shares.tryAcquire(BILLING));
    }

    @Test
    void shouldBoundTheFetchesOfAllClientsAndKeepTheClientShareOfARefusedFetch() {

        FetchShares shares = new FetchShares(8);

        for (ResourceName client : List.of(BILLING, BILLING, SHIPPING, SHIPPING)) {
            assertTrue(shares.tryAcquire(client));
        }

        // More refusals than the client has places: none may use one up.
        for (int i = 0; i < 5; i++) {
            assertFalse(shares.tryAcquire(AUDIT));
        }

        shares.release(BILLING);
        shares.release(BILLING);

        assertTrue(shares.tryAcquire(AUDIT));
        assertTrue(shares.tryAcquire(AUDIT));
        assertFalse(shares.tryAcquire(AUDIT));
    }

    @Test
    void shouldNeverExceedTheSharesConcurrently() throws Exception {

        FetchShares shares = new FetchShares(8);
        List<ResourceName> clients = List.of(BILLING, SHIPPING, AUDIT);
        AtomicInteger running = new AtomicInteger();
        AtomicInteger most = new AtomicInteger();
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(12);

        try {
            List<Future<?>> workers = new ArrayList<>();
            for (int worker = 0; worker < 12; worker++) {
                ResourceName client = clients.get(worker % clients.size());
                workers.add(executor.submit(() -> {
                    start.await();
                    for (int i = 0; i < 2_000; i++) {
                        if (shares.tryAcquire(client)) {
                            most.accumulateAndGet(running.incrementAndGet(), Math::max);
                            Thread.yield();
                            running.decrementAndGet();
                            shares.release(client);
                        }
                    }
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> worker : workers) {
                worker.get(30, TimeUnit.SECONDS);
            }
        } finally {
            executor.shutdownNow();
        }

        assertTrue(most.get() >= 1 && most.get() <= 4, "Most at once: " + most.get());

        // Every place was returned.
        for (ResourceName client : List.of(BILLING, BILLING, SHIPPING, AUDIT)) {
            assertTrue(shares.tryAcquire(client));
        }
        assertFalse(shares.tryAcquire(SHIPPING));
    }

    @Test
    void shouldRequireValidArguments() {
        assertThrows(IllegalArgumentException.class, () -> new FetchShares(0));
        assertThrows(NullPointerException.class, () -> new FetchShares(1).tryAcquire(null));
    }
}
