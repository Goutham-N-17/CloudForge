package com.cloudforge.gateway;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.BindException;
import java.net.ConnectException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RefusedPortTest {

    @Test
    void shouldRefuseConnections() throws IOException {

        try (RefusedPort refused = new RefusedPort(); Socket client = new Socket()) {

            assertThrows(ConnectException.class, () -> client.connect(
                    new InetSocketAddress(InetAddress.getLoopbackAddress(), refused.port()), 2000));
        }
    }

    @Test
    void shouldKeepItsPortFromAServerStartedLater() throws IOException {

        try (RefusedPort refused = new RefusedPort(); ServerSocket server = new ServerSocket()) {

            // A server socket allows address reuse by default, as the
            // gateway's does; the held port must still be refused to it.
            server.setReuseAddress(true);

            assertThrows(BindException.class, () -> server.bind(
                    new InetSocketAddress(InetAddress.getLoopbackAddress(), refused.port())));
        }
    }

    @Test
    void shouldNotBeGivenToAServerAskingForAnyPort() throws IOException {

        try (RefusedPort refused = new RefusedPort()) {

            for (int i = 0; i < 500; i++) {
                try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
                    assertNotEquals(refused.port(), server.getLocalPort());
                }
            }
        }
    }
}
