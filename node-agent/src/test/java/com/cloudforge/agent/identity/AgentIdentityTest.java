package com.cloudforge.agent.identity;

import com.cloudforge.agent.dto.AgentRegistrationResponse;
import com.cloudforge.common.enums.NodeStatus;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;

import java.net.URI;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class AgentIdentityTest {

    private static final URI URL =
            URI.create("http://127.0.0.1:8080");

    private static final UUID NODE_ID =
            UUID.fromString(
                    "550e8400-e29b-41d4-a716-446655440000"
            );

    private static final String NODE_NAME =
            "cloudforge-node-01";

    private static final String CREDENTIAL =
            "A".repeat(43);

    private static final Instant REGISTERED_AT =
            Instant.parse("2026-12-07T10:00:00Z");

    private static AgentIdentity identity(
            int schemaVersion,
            URI url,
            UUID nodeId,
            String nodeName,
            long epoch,
            String credential,
            int heartbeat,
            Instant registeredAt
    ) {

        return new AgentIdentity(
                schemaVersion,
                url,
                nodeId,
                nodeName,
                epoch,
                credential,
                heartbeat,
                registeredAt
        );
    }

    private static AgentIdentity validIdentity() {

        return identity(
                1,
                URL,
                NODE_ID,
                NODE_NAME,
                1,
                CREDENTIAL,
                10,
                REGISTERED_AT
        );
    }

    @Test
    void shouldCreateValidIdentity() {

        AgentIdentity identity = validIdentity();

        assertEquals(1, identity.schemaVersion());
        assertEquals(URL, identity.controlPlaneUrl());
        assertEquals(NODE_ID, identity.nodeId());
        assertEquals(NODE_NAME, identity.nodeName());
        assertEquals(1L, identity.registrationEpoch());
        assertEquals(CREDENTIAL, identity.credential());
        assertEquals(10, identity.heartbeatIntervalSeconds());
        assertEquals(REGISTERED_AT, identity.registeredAt());
    }

    @Test
    void shouldCreateIdentityFromRegistration() {

        AgentRegistrationResponse response =
                new AgentRegistrationResponse(
                        NODE_ID,
                        NODE_NAME,
                        NodeStatus.REGISTERING,
                        1,
                        CREDENTIAL,
                        10,
                        REGISTERED_AT
                );

        assertEquals(
                validIdentity(),
                AgentIdentity.fromRegistration(URL, response)
        );
    }

    @Test
    void shouldRejectMissingRegistrationResponse() {

        assertThrows(
                NullPointerException.class,
                () -> AgentIdentity.fromRegistration(URL, null)
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {
            Integer.MIN_VALUE, -1, 0, 2, 99, Integer.MAX_VALUE
    })
    void shouldRejectUnsupportedSchemaVersion(int version) {

        assertThrows(
                IllegalArgumentException.class,
                () -> identity(
                        version, URL, NODE_ID, NODE_NAME,
                        1, CREDENTIAL, 10, REGISTERED_AT
                )
        );
    }

    @Test
    void shouldRejectMissingControlPlaneUrl() {

        assertThrows(
                NullPointerException.class,
                () -> identity(
                        1, null, NODE_ID, NODE_NAME,
                        1, CREDENTIAL, 10, REGISTERED_AT
                )
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "http://example.com",
            "http://localhost:8080",
            "ftp://127.0.0.1",
            "https://example.com/api",
            "https://example.com?token=test",
            "https://user@example.com",
            "https://example.com#fragment"
    })
    void shouldRejectInvalidControlPlaneUrl(String url) {

        assertThrows(
                IllegalArgumentException.class,
                () -> identity(
                        1, URI.create(url), NODE_ID, NODE_NAME,
                        1, CREDENTIAL, 10, REGISTERED_AT
                )
        );
    }

    @Test
    void shouldCanonicalizeControlPlaneUrl() {

        AgentIdentity identity = identity(
                1,
                URI.create("HTTP://127.0.0.1:8080/"),
                NODE_ID,
                NODE_NAME,
                1,
                CREDENTIAL,
                10,
                REGISTERED_AT
        );

        assertEquals(URL, identity.controlPlaneUrl());
    }

    @Test
    void shouldRejectMissingNodeId() {

        assertThrows(
                NullPointerException.class,
                () -> identity(
                        1, URL, null, NODE_NAME,
                        1, CREDENTIAL, 10, REGISTERED_AT
                )
        );
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            " ",
            "\t",
            " node",
            "node ",
            "node\0name"
    })
    void shouldRejectInvalidNodeName(String nodeName) {

        assertThrows(
                IllegalArgumentException.class,
                () -> identity(
                        1, URL, NODE_ID, nodeName,
                        1, CREDENTIAL, 10, REGISTERED_AT
                )
        );
    }

    @Test
    void shouldRejectOversizedNodeName() {

        assertThrows(
                IllegalArgumentException.class,
                () -> identity(
                        1, URL, NODE_ID, "x".repeat(129),
                        1, CREDENTIAL, 10, REGISTERED_AT
                )
        );
    }

    @Test
    void shouldAcceptMaximumNodeNameLength() {

        String name = "x".repeat(128);

        assertEquals(
                name,
                identity(
                        1, URL, NODE_ID, name,
                        1, CREDENTIAL, 10, REGISTERED_AT
                ).nodeName()
        );
    }

    @ParameterizedTest
    @ValueSource(longs = {
            Long.MIN_VALUE, -100, -1, 0
    })
    void shouldRejectInvalidRegistrationEpoch(long epoch) {

        assertThrows(
                IllegalArgumentException.class,
                () -> identity(
                        1, URL, NODE_ID, NODE_NAME,
                        epoch, CREDENTIAL, 10, REGISTERED_AT
                )
        );
    }

    @ParameterizedTest
    @ValueSource(longs = {
            1, 2, 100, Long.MAX_VALUE
    })
    void shouldAcceptPositiveRegistrationEpoch(long epoch) {

        assertEquals(
                epoch,
                identity(
                        1, URL, NODE_ID, NODE_NAME,
                        epoch, CREDENTIAL, 10, REGISTERED_AT
                ).registrationEpoch()
        );
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            "invalid",
            " ",
            "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAB",
            "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA!"
    })
    void shouldRejectInvalidCredential(String credential) {

        assertThrows(
                IllegalArgumentException.class,
                () -> identity(
                        1, URL, NODE_ID, NODE_NAME,
                        1, credential, 10, REGISTERED_AT
                )
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {
            Integer.MIN_VALUE, -10, -1, 0
    })
    void shouldRejectInvalidHeartbeatInterval(int interval) {

        assertThrows(
                IllegalArgumentException.class,
                () -> identity(
                        1, URL, NODE_ID, NODE_NAME,
                        1, CREDENTIAL, interval, REGISTERED_AT
                )
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {
            1, 10, 60, Integer.MAX_VALUE
    })
    void shouldAcceptPositiveHeartbeatInterval(int interval) {

        assertEquals(
                interval,
                identity(
                        1, URL, NODE_ID, NODE_NAME,
                        1, CREDENTIAL, interval, REGISTERED_AT
                ).heartbeatIntervalSeconds()
        );
    }

    @Test
    void shouldRejectMissingRegistrationTimestamp() {

        assertThrows(
                NullPointerException.class,
                () -> identity(
                        1, URL, NODE_ID, NODE_NAME,
                        1, CREDENTIAL, 10, null
                )
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "http://127.0.0.1:8080",
            "http://127.0.0.1:8080/",
            "HTTP://127.0.0.1:8080"
    })
    void shouldMatchEquivalentControlPlaneUrls(String url) {

        assertTrue(
                validIdentity().matchesControlPlane(
                        URI.create(url)
                )
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "http://127.0.0.1:8081",
            "https://127.0.0.1:8080",
            "https://example.com",
            "http://127.0.0.1"
    })
    void shouldRejectDifferentControlPlaneUrls(String url) {

        assertFalse(
                validIdentity().matchesControlPlane(
                        URI.create(url)
                )
        );
    }

    @Test
    void shouldAllowMissingConfiguredNodeName() {

        assertTrue(validIdentity().matchesNodeName(null));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "cloudforge-node-01",
            " cloudforge-node-01 ",
            "\tcloudforge-node-01"
    })
    void shouldMatchConfiguredNodeName(String name) {

        assertTrue(validIdentity().matchesNodeName(name));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            " ",
            "another-node",
            "Cloudforge-node-01"
    })
    void shouldRejectDifferentNodeName(String name) {

        assertFalse(validIdentity().matchesNodeName(name));
    }

    @Test
    void shouldRedactSensitiveIdentityInformation() {

        String diagnostic = validIdentity().toString();

        assertFalse(diagnostic.contains(CREDENTIAL));

        assertFalse(diagnostic.contains(NODE_NAME));

        assertFalse(diagnostic.contains(URL.toString()));

        assertTrue(
                diagnostic.contains("credential=REDACTED")
        );
    }

    @Test
    void shouldProvideValueBasedEquality() {

        AgentIdentity first = validIdentity();

        AgentIdentity second = validIdentity();

        assertNotSame(first, second);

        assertEquals(first, second);

        assertEquals(first.hashCode(), second.hashCode());
    }

    @Test
    void shouldDistinguishDifferentRegistrationEpochs() {

        AgentIdentity newer = identity(
                1, URL, NODE_ID, NODE_NAME,
                2, CREDENTIAL, 10, REGISTERED_AT
        );

        assertNotEquals(validIdentity(), newer);
    }
}