package com.cloudforge.gateway.proxy;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.CountDownLatch;

/**
 * A backend that writes scripted bytes, for answers that a correct
 * HTTP server would not produce: malformed responses, stalls and
 * hop-by-hop headers.
 */
final class RawBackend implements AutoCloseable {

    @FunctionalInterface
    interface Script {
        void run(OutputStream output, RawBackend backend) throws IOException, InterruptedException;
    }

    private final ServerSocket socket;
    private final Thread acceptor;
    private final CountDownLatch release = new CountDownLatch(1);

    RawBackend(Script script) throws IOException {

        socket = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
        acceptor = Thread.ofPlatform().daemon().start(() -> {
            while (!socket.isClosed()) {
                try {
                    Socket connection = socket.accept();
                    Thread.ofPlatform().daemon().start(() -> serve(connection, script, this));
                } catch (IOException closed) {
                    return;
                }
            }
        });
    }

    int port() {
        return socket.getLocalPort();
    }

    /** Blocks a script until the backend is closed. */
    void stall() throws InterruptedException {
        release.await();
    }

    @Override
    public void close() throws IOException {
        release.countDown();
        socket.close();
        acceptor.interrupt();
    }

    private static void serve(Socket connection, Script script, RawBackend backend) {

        try (connection) {
            readHead(connection.getInputStream());
            OutputStream output = connection.getOutputStream();
            script.run(output, backend);
            output.flush();
        } catch (IOException ignored) {
            // The gateway closed the connection.
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private static void readHead(InputStream input) throws IOException {

        ByteArrayOutputStream head = new ByteArrayOutputStream();
        int matched = 0;
        byte[] end = {'\r', '\n', '\r', '\n'};

        while (matched < end.length) {
            int next = input.read();
            if (next == -1) {
                return;
            }
            head.write(next);
            matched = next == end[matched] ? matched + 1 : (next == '\r' ? 1 : 0);
        }
    }
}
