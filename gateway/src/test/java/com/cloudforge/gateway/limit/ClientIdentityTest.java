package com.cloudforge.gateway.limit;

import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClientIdentityTest {

    private static final InetSocketAddress DIRECT = peer("203.0.113.7");
    private static final InetSocketAddress PROXY = peer("10.0.0.2");
    private static final InetSocketAddress INNER_PROXY = peer("10.0.0.3");

    private final ClientIdentity trusting = new ClientIdentity(Set.of(
            PROXY.getAddress(), INNER_PROXY.getAddress()));

    @Test
    void shouldChargeThePeerWhenNoProxyIsTrusted() {

        ClientIdentity identity = ClientIdentity.peerOnly();

        assertEquals("203.0.113.7", identity.resolve(DIRECT, List.of()));
        assertEquals("203.0.113.7", identity.resolve(DIRECT, List.of("198.51.100.1")));
    }

    @Test
    void shouldIgnoreForwardedHeadersFromAnUntrustedPeer() {
        assertEquals("203.0.113.7", trusting.resolve(DIRECT, List.of("198.51.100.1")));
    }

    @Test
    void shouldReadTheClientBehindATrustedProxy() {

        assertEquals("198.51.100.1", trusting.resolve(PROXY, List.of("198.51.100.1")));
        assertEquals("198.51.100.1", trusting.resolve(PROXY, List.of(" 198.51.100.1 ")));
    }

    @Test
    void shouldTakeTheRightmostAddressThatIsNotATrustedProxy() {

        assertEquals("198.51.100.1",
                trusting.resolve(PROXY, List.of("192.0.2.66, 198.51.100.1, 10.0.0.3")));
        assertEquals("198.51.100.1",
                trusting.resolve(PROXY, List.of("192.0.2.66", "198.51.100.1, 10.0.0.3")));
    }

    @Test
    void shouldChargeTheFirstHopWhenEveryHopIsTrusted() {
        assertEquals("10.0.0.3", trusting.resolve(PROXY, List.of("10.0.0.3, 10.0.0.2")));
    }

    @Test
    void shouldChargeThePeerWhenTheForwardedHeaderIsMissingOrMalformed() {

        assertEquals("10.0.0.2", trusting.resolve(PROXY, List.of()));
        assertEquals("10.0.0.2", trusting.resolve(PROXY, List.of("")));
        assertEquals("10.0.0.2", trusting.resolve(PROXY, List.of("unknown")));
        assertEquals("10.0.0.2", trusting.resolve(PROXY, List.of("198.51.100.1, example.com")));
        assertEquals("10.0.0.2", trusting.resolve(PROXY, List.of("198.51.100.1:443")));
        assertEquals("10.0.0.2", trusting.resolve(PROXY, List.of("999.1.1.1")));
        assertEquals("10.0.0.2", trusting.resolve(PROXY, List.of("01.2.3.4")));
        assertEquals("10.0.0.2", trusting.resolve(PROXY,
                List.of(String.join(",", Collections.nCopies(ClientIdentity.MAX_FORWARDED_ADDRESSES + 1,
                        "198.51.100.1")))));
    }

    @Test
    void shouldWriteIpv6AddressesInOneForm() {

        ClientIdentity identity = new ClientIdentity(Set.of(PROXY.getAddress()));

        assertEquals("2001:db8:0:0:0:0:0:1", identity.resolve(PROXY, List.of("2001:db8::1")));
        assertEquals("2001:db8:0:0:0:0:0:1", identity.resolve(PROXY, List.of("2001:DB8:0::1")));
    }

    @Test
    void shouldParseOnlyAddressLiterals() {

        assertTrue(ClientIdentity.parseLiteral("127.0.0.1").isPresent());
        assertTrue(ClientIdentity.parseLiteral("::1").isPresent());
        assertEquals(Optional.empty(), ClientIdentity.parseLiteral("localhost"));
        assertEquals(Optional.empty(), ClientIdentity.parseLiteral("dead:beef::zz"));
        assertEquals(Optional.empty(), ClientIdentity.parseLiteral("1.2.3"));
        assertEquals(Optional.empty(), ClientIdentity.parseLiteral("fe80::1%eth0"));
        assertEquals(Optional.empty(), ClientIdentity.parseLiteral(null));
    }

    private static InetSocketAddress peer(String address) {
        return new InetSocketAddress(ClientIdentity.parseLiteral(address).orElseThrow(), 40000);
    }
}
