package com.cloudforge.gateway.limit;

import com.cloudforge.gateway.route.RouteKey;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RateLimitPoliciesTest {

    private static final RouteKey WEB = new RouteKey("demo", "web");
    private static final RouteKey API = new RouteKey("demo", "api");
    private static final RouteKey ADMIN = new RouteKey("ops", "admin");

    @Test
    void shouldPreferARouteOverrideToTheDefault() {

        RateLimitPolicies policies = new RateLimitPolicies(
                Optional.of(RateLimitPolicy.perSecond(20, 10)),
                RateLimitPolicies.parseOverrides("demo/api=5:1, ops/admin=off"));

        assertEquals(Optional.of(RateLimitPolicy.perSecond(20, 10)), policies.forRoute(WEB));
        assertEquals(Optional.of(RateLimitPolicy.perSecond(5, 1)), policies.forRoute(API));
        assertEquals(Optional.empty(), policies.forRoute(ADMIN));
    }

    @Test
    void shouldLimitOnlyOverriddenRoutesWithoutADefault() {

        RateLimitPolicies policies = new RateLimitPolicies(Optional.empty(),
                RateLimitPolicies.parseOverrides("demo/api=5:1"));

        assertFalse(policies.forRoute(WEB).isPresent());
        assertTrue(policies.forRoute(API).isPresent());
        assertFalse(RateLimitPolicies.DISABLED.forRoute(API).isPresent());
    }

    @Test
    void shouldReadNoOverridesFromAnEmptyValue() {

        assertEquals(Map.of(), RateLimitPolicies.parseOverrides(null));
        assertEquals(Map.of(), RateLimitPolicies.parseOverrides(" "));
    }

    @Test
    void shouldRefuseMalformedOverridesWithoutEchoingThem() {

        for (String text : new String[]{
                "demo/web", "demo/web=", "demo=5:1", "demo/web/x=5:1", "Demo/web=5:1",
                "demo/web=5", "demo/web=0:1", "demo/web=5:0", "demo/web=5:1:2", "demo/web=-5:1",
                "demo/web=99999999:1", "demo/web=5:1,", "demo/web=secret-token"}) {

            IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                    () -> RateLimitPolicies.parseOverrides(text), text);
            assertFalse(error.getMessage().contains("secret"), text);
        }
    }

    @Test
    void shouldRefuseTwoLimitsForOneRoute() {
        assertThrows(IllegalArgumentException.class,
                () -> RateLimitPolicies.parseOverrides("demo/web=5:1,demo/web=off"));
    }
}
