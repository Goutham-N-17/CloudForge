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
 *
 * <p>Another process can still take a port between the check and the
 * start of the broker, for example a suite that runs at the same time.
 * Callers then start again on another port, at most
 * {@link #BIND_ATTEMPTS} times.
 */
final class FreePorts {

    private static final int FIRST = 20_000;
    private static final int LAST = 31_999;
    private static final int ATTEMPTS = 1_000;

    /** Starts on new ports before a lost port counts as a failure. */
    static final int BIND_ATTEMPTS = 5;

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

    /**
     * Whether a broker process could not listen because the port was
     * taken after it was chosen.
     */
    static boolean wasTaken(String output, int port) {
        return output.contains("Broker could not listen on /127.0.0.1:" + port + ": BindException");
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
