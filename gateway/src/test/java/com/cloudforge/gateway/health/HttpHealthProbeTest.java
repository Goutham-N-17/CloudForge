package com.cloudforge.gateway.health;

import com.cloudforge.gateway.backend.Backend;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HttpHealthProbeTest {

    private final HttpHealthProbe probe = new HttpHealthProbe(Duration.ofMillis(500));

    /**
     * For answers that must count as a success. The first request of a
     * new HTTP client loads and compiles much of the client, which on
     * one busy CPU took longer than the 500 ms of the default probe.
     */
    private final HttpHealthProbe patientProbe = new HttpHealthProbe(Duration.ofSeconds(10));

    private final List<AutoCloseable> resources = new ArrayList<>();

    @AfterEach
    void close() throws Exception {

        probe.close();
        patientProbe.close();

        for (AutoCloseable resource : resources) {
            resource.close();
        }
    }

    @Test
    void shouldSucceedForAnyAnswerBelowFiveHundred() throws IOException {

        AtomicInteger status = new AtomicInteger(200);
        AtomicReference<String> path = new AtomicReference<>();
        List<String> agents = Collections.synchronizedList(new ArrayList<>());
        int port = server(exchange -> {
            path.set(exchange.getRequestURI().getRawPath());
            agents.add(exchange.getRequestHeaders().getFirst("User-Agent"));
            exchange.sendResponseHeaders(status.get(), -1);
            exchange.close();
        });

        assertTrue(patientProbe.check(backend(port)));

        status.set(404);
        assertTrue(patientProbe.check(backend(port)));

        status.set(302);
        assertTrue(patientProbe.check(backend(port)));

        assertEquals("/", path.get());
        assertEquals("cloudforge-gateway-health", agents.getFirst());
    }

    @Test
    void shouldFailForServerErrors() throws IOException {

        int port = server(exchange -> {
            exchange.sendResponseHeaders(503, -1);
            exchange.close();
        });

        assertFalse(probe.check(backend(port)));
    }

    @Test
    void shouldFailWhenNothingListens() throws IOException {

        int port;
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            port = socket.getLocalPort();
        }

        assertFalse(probe.check(backend(port)));
    }

    @Test
    void shouldFailWithinTheTimeoutWhenTheBackendDoesNotAnswer() throws IOException {

        ServerSocket silent = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
        List<Socket> accepted = Collections.synchronizedList(new ArrayList<>());
        resources.add(silent);
        resources.add(() -> accepted.forEach(socket -> {
            try {
                socket.close();
            } catch (IOException ignored) {
                // closing a test socket
            }
        }));

        Thread acceptor = new Thread(() -> {
            try {
                while (true) {
                    accepted.add(silent.accept());
                }
            } catch (IOException closed) {
                // the test ended
            }
        });
        acceptor.setDaemon(true);
        acceptor.start();

        long started = System.nanoTime();

        assertFalse(probe.check(backend(silent.getLocalPort())));

        long elapsed = Duration.ofNanos(System.nanoTime() - started).toMillis();

        assertTrue(elapsed >= 400, "The probe gave up after " + elapsed + " ms");
        assertTrue(elapsed < 5_000, "The probe took " + elapsed + " ms");
    }

    @Test
    void shouldSucceedWithoutReadingALongBody() throws IOException {

        int port = server(exchange -> {
            exchange.sendResponseHeaders(200, 0);
            try {
                exchange.getResponseBody().write(new byte[1024]);
                exchange.getResponseBody().flush();
                Thread.sleep(5_000);
            } catch (InterruptedException | IOException ignored) {
                // the probe closed the connection
            }
            exchange.close();
        });

        long started = System.nanoTime();

        assertTrue(patientProbe.check(backend(port)));
        assertTrue(Duration.ofNanos(System.nanoTime() - started).toMillis() < 4_000);
    }

    private int server(com.sun.net.httpserver.HttpHandler handler) throws IOException {

        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        ExecutorService threads = Executors.newCachedThreadPool(runnable -> {
            Thread thread = new Thread(runnable);
            thread.setDaemon(true);
            return thread;
        });

        server.createContext("/", handler);
        server.setExecutor(threads);
        server.start();
        resources.add(() -> {
            server.stop(0);
            threads.shutdownNow();
        });

        return server.getAddress().getPort();
    }

    private static Backend backend(int port) {
        return new Backend(UUID.randomUUID(), port, Instant.parse("2026-12-16T10:00:00Z"));
    }
}
