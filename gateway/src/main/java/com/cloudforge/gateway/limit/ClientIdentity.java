package com.cloudforge.gateway.limit;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Decides which client address a request is charged to.
 *
 * <p>The address is the TCP peer of the connection. Only when the peer
 * is a configured trusted proxy is X-Forwarded-For read: its addresses
 * are walked from the right, trusted proxies are skipped, and the
 * first address that is not a trusted proxy is the client. A missing
 * or malformed header leaves the peer as the client, so a client that
 * connects directly cannot choose the address it is charged to.
 */
public final class ClientIdentity {

    public static final int MAX_FORWARDED_ADDRESSES = 32;

    private static final Pattern IPV4 = Pattern.compile(
            "(?:(?:25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)\\.){3}(?:25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)");
    private static final Pattern IPV6 = Pattern.compile("[0-9A-Fa-f:.]{2,45}");

    private final Set<InetAddress> trustedProxies;

    public ClientIdentity(Collection<InetAddress> trustedProxies) {
        this.trustedProxies = Set.copyOf(Objects.requireNonNull(trustedProxies, "Trusted proxies are required"));
    }

    /** No proxy is trusted: every request is charged to its peer. */
    public static ClientIdentity peerOnly() {
        return new ClientIdentity(Set.of());
    }

    /**
     * Resolves the client of a request.
     *
     * @param peer         the remote address of the connection
     * @param forwardedFor the values of every X-Forwarded-For line, may be empty
     */
    public String resolve(InetSocketAddress peer, List<String> forwardedFor) {

        InetAddress peerAddress = Objects.requireNonNull(peer, "Peer is required").getAddress();

        if (peerAddress == null || !trustedProxies.contains(peerAddress)) {
            return canonical(peer);
        }

        Optional<List<InetAddress>> chain = chain(forwardedFor);

        if (chain.isEmpty() || chain.get().isEmpty()) {
            return peerAddress.getHostAddress();
        }

        List<InetAddress> hops = chain.get();

        for (int i = hops.size() - 1; i >= 0; i--) {
            if (!trustedProxies.contains(hops.get(i))) {
                return hops.get(i).getHostAddress();
            }
        }

        return hops.getFirst().getHostAddress();
    }

    /**
     * Reads an IP address literal without any name lookup.
     *
     * @return empty when the text is not an IPv4 or IPv6 literal
     */
    public static Optional<InetAddress> parseLiteral(String text) {

        if (text == null) {
            return Optional.empty();
        }

        String value = text.trim();

        if (!IPV4.matcher(value).matches() && !(value.contains(":") && IPV6.matcher(value).matches())) {
            return Optional.empty();
        }

        try {
            // brackets make an invalid IPv6 literal fail without a name lookup
            return Optional.of(InetAddress.getByName(value.contains(":") ? "[" + value + "]" : value));
        } catch (UnknownHostException exception) {
            return Optional.empty();
        }
    }

    private static Optional<List<InetAddress>> chain(List<String> forwardedFor) {

        List<InetAddress> hops = new ArrayList<>();

        for (String line : forwardedFor) {
            for (String part : line.split(",", -1)) {
                if (hops.size() == MAX_FORWARDED_ADDRESSES) {
                    return Optional.empty();
                }
                Optional<InetAddress> address = parseLiteral(part);
                if (address.isEmpty()) {
                    return Optional.empty();
                }
                hops.add(address.get());
            }
        }

        return Optional.of(hops);
    }

    private static String canonical(InetSocketAddress peer) {
        return peer.getAddress() == null ? peer.getHostString() : peer.getAddress().getHostAddress();
    }
}
