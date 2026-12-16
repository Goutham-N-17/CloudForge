package com.cloudforge.gateway.proxy;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * An HTTP backend on the loopback address that records every request
 * before it answers, so a test that has the answer also sees the record.
 */
final class RecordingBackend implements AutoCloseable {

    record Received(String method, String target, Map<String, List<String>> headers, byte[] body) {

        String header(String name) {
            List<String> values = headers.get(name.toLowerCase());
            return values == null ? null : String.join(",", values);
        }
    }

    @FunctionalInterface
    interface Responder {
        void respond(HttpExchange exchange, Received received) throws IOException;
    }

    private final HttpServer server;
    // Platform threads: the listener of the JDK writes inside synchronized
    // methods, which would pin virtual threads to their carriers.
    private final ExecutorService executor = Executors.newCachedThreadPool(task -> {
        Thread thread = new Thread(task, "recording-backend");
        thread.setDaemon(true);
        return thread;
    });
    private final List<Received> received = new CopyOnWriteArrayList<>();

    RecordingBackend(Responder responder) throws IOException {
        this(0, responder);
    }

    /** Listens on the given port, or on a free one for port 0. */
    RecordingBackend(int port, Responder responder) throws IOException {

        server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
        server.createContext("/", exchange -> {
            try (exchange) {
                Received request = record(exchange);
                received.add(request);
                responder.respond(exchange, request);
            }
        });
        server.setExecutor(executor);
        server.start();
    }

    int port() {
        return server.getAddress().getPort();
    }

    List<Received> received() {
        return received;
    }

    @Override
    public void close() {
        server.stop(0);
        executor.shutdownNow();
    }

    private static Received record(HttpExchange exchange) throws IOException {

        Map<String, List<String>> headers = new TreeMap<>();
        Headers requestHeaders = exchange.getRequestHeaders();
        requestHeaders.forEach((name, values) -> headers.put(name.toLowerCase(), List.copyOf(values)));

        byte[] body;
        try (InputStream input = exchange.getRequestBody()) {
            body = input.readAllBytes();
        }

        return new Received(
                exchange.getRequestMethod(),
                exchange.getRequestURI().getRawPath()
                        + (exchange.getRequestURI().getRawQuery() == null
                        ? "" : "?" + exchange.getRequestURI().getRawQuery()),
                headers,
                body);
    }
}
