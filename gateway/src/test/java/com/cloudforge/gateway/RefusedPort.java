package com.cloudforge.gateway;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;

/**
 * A loopback port that refuses connections and that no other socket can
 * take while it is open: bound, never listening and without
 * SO_REUSEADDR. A port read from a closed socket is free again, and a
 * server started later, such as the gateway under test, can be given it
 * and would then answer in place of the refused backend.
 */
public final class RefusedPort implements AutoCloseable {

    private final Socket socket = new Socket();

    public RefusedPort() throws IOException {

        socket.setReuseAddress(false);
        socket.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0));
    }

    public int port() {
        return socket.getLocalPort();
    }

    @Override
    public void close() throws IOException {
        socket.close();
    }
}
