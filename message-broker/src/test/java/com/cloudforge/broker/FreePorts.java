package com.cloudforge.broker;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Ports for brokers that a test starts as their own process.
 *
 * <p>The port is chosen before the broker listens on it. A port that
 * the system assigns can be assigned again to any other connection or
 * test in between, so the ports here lie below the ranges from which
 * Linux and Windows assign ports. No port is returned twice.
 */
final class FreePorts {

    private static final int FIRST = 20_000;
    private static final int LAST = 31_999;
    private static final int ATTEMPTS = 1_000;

    private static final Set<Integer> USED = ConcurrentHashMap.newKeySet();

    private FreePorts() {
    }

    static int next() throws IOException {

        for (int attempt = 0; attempt < ATTEMPTS; attempt++) {

            int port = ThreadLocalRandom.current().nextInt(FIRST, LAST + 1);

            if (USED.add(port) && isFree(port)) {
                return port;
            }
        }

        throw new IOException("No free port between " + FIRST + " and " + LAST);
    }

    private static boolean isFree(int port) {
        try (ServerSocket socket = new ServerSocket()) {
            socket.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), port));
            return true;
        } catch (IOException taken) {
            return false;
        }
    }
}
