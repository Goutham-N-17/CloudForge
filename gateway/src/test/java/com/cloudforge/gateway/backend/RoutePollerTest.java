package com.cloudforge.gateway.backend;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static com.cloudforge.gateway.backend.RouteTableTest.T0;
import static com.cloudforge.gateway.backend.RouteTableTest.WEB;
import static com.cloudforge.gateway.backend.RouteTableTest.backend;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Timeout(value = 30, unit = TimeUnit.SECONDS)
class RoutePollerTest {

    private final Backend one = backend("00000000-0000-0000-0000-000000000001", 18081, 0);
    private final Backend two = backend("00000000-0000-0000-0000-000000000002", 18082, 1);

    private final BackendRegistry registry = new BackendRegistry();
    private final List<String> logs = new CopyOnWriteArrayList<>();

    /** Answers in order; an exception answer is thrown. */
    private final Deque<Object> answers = new ArrayDeque<>();

    private final RouteSource source = () -> {
        Object answer = answers.removeFirst();
        if (answer instanceof RouteFetchException exception) {
            throw exception;
        }
        return (RouteTable) answer;
    };

    @Test
    void shouldInstallValidAnswersAndLogChangesOnly() throws Exception {

        RouteTable first = new RouteTable(T0, Map.of(WEB, List.of(one)));
        RouteTable same = new RouteTable(T0.plusSeconds(2), Map.of(WEB, List.of(one)));
        RouteTable grown = new RouteTable(T0.plusSeconds(4), Map.of(WEB, List.of(one, two)));
        answers.addAll(List.of(first, same, grown));

        try (RoutePoller poller = new RoutePoller(source, registry, logs::add)) {
            assertTrue(poller.poll());
            assertTrue(poller.poll());
            assertTrue(poller.poll());

            assertSame(grown, registry.current());
            assertEquals(List.of(
                    "Routes updated: 1 routes, 1 backends",
                    "Routes updated: 1 routes, 2 backends"), logs);
        }
    }

    @Test
    void shouldKeepTheRoutesWhenAPollFails() throws Exception {

        RouteTable first = new RouteTable(T0, Map.of(WEB, List.of(one)));
        answers.add(first);
        answers.add(new RouteFetchException("The Control Plane could not be reached"));
        answers.add(new RouteFetchException("The Control Plane could not be reached"));
        answers.add(new RouteTable(T0.plusSeconds(6), Map.of()));

        try (RoutePoller poller = new RoutePoller(source, registry, logs::add)) {
            poller.poll();
            assertFalse(poller.poll());
            assertFalse(poller.poll());
            assertSame(first, registry.current());

            assertTrue(poller.poll());
            assertTrue(registry.current().backends(WEB).isEmpty());

            assertEquals(List.of(
                    "Routes updated: 1 routes, 1 backends",
                    "Route update failed, keeping the current routes: The Control Plane could not be reached",
                    "Route updates recovered",
                    "Routes updated: 0 routes, 0 backends"), logs);
        }
    }

    @Test
    void shouldIgnoreAnOlderAnswer() throws Exception {

        answers.add(new RouteTable(T0.plusSeconds(4), Map.of()));
        answers.add(new RouteTable(T0, Map.of(WEB, List.of(one))));

        try (RoutePoller poller = new RoutePoller(source, registry, logs::add)) {
            poller.poll();
            assertFalse(poller.poll());
            assertTrue(registry.current().backends(WEB).isEmpty());
            assertTrue(logs.contains("Route answer ignored: older than the routes in use"));
        }
    }

    @Test
    void shouldPollRepeatedlyAfterStartAndSurviveUnexpectedErrors() throws Exception {

        CountDownLatch polls = new CountDownLatch(3);
        RouteSource failing = () -> {
            polls.countDown();
            if (polls.getCount() == 2) {
                throw new IllegalStateException("unexpected");
            }
            return new RouteTable(T0, Map.of(WEB, List.of(one)));
        };

        try (RoutePoller poller = new RoutePoller(failing, registry, logs::add)) {
            poller.start(Duration.ofMillis(10));
            assertTrue(polls.await(10, TimeUnit.SECONDS));
        }

        assertEquals(1, registry.current().backendCount());
        assertTrue(logs.contains("Route update failed: IllegalStateException"));
    }

    @Test
    void shouldCloseItsSource() {

        CountDownLatch closed = new CountDownLatch(1);

        class ClosingSource implements RouteSource, AutoCloseable {
            @Override
            public RouteTable fetch() {
                return RouteTable.EMPTY;
            }

            @Override
            public void close() {
                closed.countDown();
            }
        }

        new RoutePoller(new ClosingSource(), registry, logs::add).close();

        assertEquals(0, closed.getCount());
    }

    @Test
    void shouldRejectInvalidIntervals() {
        try (RoutePoller poller = new RoutePoller(source, registry, logs::add)) {
            assertThrows(IllegalArgumentException.class, () -> poller.start(Duration.ZERO));
        }
    }
}
