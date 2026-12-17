package com.cloudforge.broker.auth;

import com.cloudforge.broker.model.ResourceName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class BrokerAuthenticatorTest {

    private static final String ADMIN_TOKEN = "admin-token-0123456789";
    private static final String BILLING_TOKEN = "billing-token-0123456789";
    private static final String AUDIT_TOKEN = "audit-token-0123456789";

    private final BrokerAuthenticator authenticator = new BrokerAuthenticator(
            Optional.of(TokenHash.of(ADMIN_TOKEN)),
            Map.of(new ResourceName("billing"), TokenHash.of(BILLING_TOKEN),
                    new ResourceName("audit"), TokenHash.of(AUDIT_TOKEN)));

    @Test
    void shouldAuthenticateTheAdministrator() {

        assertEquals(Optional.of(Principal.ADMIN), authenticator.authenticate(List.of("Bearer " + ADMIN_TOKEN)));
    }

    @Test
    void shouldAuthenticateEachClient() {

        assertEquals(Optional.of(new Principal.Client(new ResourceName("billing"))),
                authenticator.authenticate(List.of("Bearer " + BILLING_TOKEN)));
        assertEquals(Optional.of(new Principal.Client(new ResourceName("audit"))),
                authenticator.authenticate(List.of("Bearer " + AUDIT_TOKEN)));
    }

    @Test
    void shouldAcceptTheSchemeInAnyCase() {

        assertEquals(Optional.of(Principal.ADMIN), authenticator.authenticate(List.of("bearer " + ADMIN_TOKEN)));
        assertEquals(Optional.of(Principal.ADMIN), authenticator.authenticate(List.of("BEARER " + ADMIN_TOKEN)));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            "Bearer",
            "Bearer ",
            "Bearer  admin-token-0123456789",
            "Bearer admin-token-0123456789 ",
            "Basic admin-token-0123456789",
            "admin-token-0123456789",
            "Bearer admin-token-012345678",
            "Bearer unknown-token",
            "Bearer admin\ttoken"
    })
    void shouldRejectMalformedOrUnknownTokens(String header) {

        assertEquals(Optional.empty(), authenticator.authenticate(List.of(header)));
    }

    @Test
    void shouldRejectMissingOrRepeatedHeaders() {

        List<String> withNull = new ArrayList<>();
        withNull.add(null);

        assertEquals(Optional.empty(), authenticator.authenticate(null));
        assertEquals(Optional.empty(), authenticator.authenticate(List.of()));
        assertEquals(Optional.empty(), authenticator.authenticate(withNull));
        assertEquals(Optional.empty(), authenticator.authenticate(
                List.of("Bearer " + ADMIN_TOKEN, "Bearer " + ADMIN_TOKEN)));
    }

    @Test
    void shouldRejectTokensLongerThanTheLimit() {

        String longest = "t".repeat(BrokerAuthenticator.MAX_TOKEN_LENGTH);
        String tooLong = longest + "t";

        BrokerAuthenticator withLongToken = new BrokerAuthenticator(
                Optional.empty(), Map.of(new ResourceName("long"), TokenHash.of(longest)));
        BrokerAuthenticator withTooLongToken = new BrokerAuthenticator(
                Optional.empty(), Map.of(new ResourceName("long"), TokenHash.of(tooLong)));

        assertEquals(Optional.of(new Principal.Client(new ResourceName("long"))),
                withLongToken.authenticate(List.of("Bearer " + longest)));
        assertEquals(Optional.empty(), withTooLongToken.authenticate(List.of("Bearer " + tooLong)));
    }

    @Test
    void shouldAuthenticateNobodyWithoutHashes() {

        BrokerAuthenticator empty = new BrokerAuthenticator(Optional.empty(), Map.of());

        assertEquals(Optional.empty(), empty.authenticate(List.of("Bearer " + ADMIN_TOKEN)));
    }

    @Test
    void shouldRequireItsArguments() {

        assertThrows(NullPointerException.class, () -> new BrokerAuthenticator(null, Map.of()));
        assertThrows(NullPointerException.class, () -> new BrokerAuthenticator(Optional.empty(), null));
        assertThrows(NullPointerException.class, () -> new Principal.Client(null));
    }
}
