package com.cloudforge.gateway.route;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.net.URI;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RouteParserTest {

    private static RoutedRequest routed(String target) {
        return assertInstanceOf(RouteParser.Routed.class,
                RouteParser.parse(URI.create(target))).request();
    }

    @Test
    void shouldMapPrefixToRouteAndKeepRest() {

        RoutedRequest request = routed("/apps/demo/web/orders/17?expand=items&limit=5");

        assertEquals(new RouteKey("demo", "web"), request.route());
        assertEquals("/orders/17", request.upstreamPath());
        assertEquals("expand=items&limit=5", request.rawQuery());
        assertEquals("/orders/17?expand=items&limit=5", request.upstreamTarget());
    }

    @Test
    void shouldUseRootWhenNothingFollowsTheApplication() {

        assertEquals("/", routed("/apps/demo/web").upstreamPath());
        assertEquals("/", routed("/apps/demo/web/").upstreamPath());
        assertNull(routed("/apps/demo/web").rawQuery());
    }

    @Test
    void shouldPreserveEncodingWithoutDecoding() {

        RoutedRequest request = routed("/apps/demo/web/a%20b/%2Fslash/%C3%A9?q=a%26b&x=%2B");

        assertEquals("/a%20b/%2Fslash/%C3%A9", request.upstreamPath());
        assertEquals("q=a%26b&x=%2B", request.rawQuery());
    }

    @Test
    void shouldKeepEmptyQuery() {

        assertEquals("/?", routed("/apps/demo/web/?").upstreamTarget());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/", "/apps", "/apps/", "/apps/demo", "/apps/demo/", "/api/v1/deployments",
            "/apps/Demo/web", "/apps/demo/Web", "/apps/-demo/web", "/apps/demo/web-",
            "/apps/de_mo/web", "/apps/demo/w%65b", "/application/demo/web"
    })
    void shouldNotRouteUnknownOrImpossibleNames(String target) {

        assertInstanceOf(RouteParser.NotRouted.class, RouteParser.parse(URI.create(target)));
    }

    @Test
    void shouldNotRouteNamesLongerThanTheControlPlaneAllows() {

        String longName = "a".repeat(64);

        assertInstanceOf(RouteParser.NotRouted.class,
                RouteParser.parse(URI.create("/apps/" + longName + "/web")));

        assertInstanceOf(RouteParser.Routed.class,
                RouteParser.parse(URI.create("/apps/" + "a".repeat(63) + "/web")));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "http://example.org/apps/demo/web/",
            "http://127.0.0.1:8080/apps/demo/web/",
            "//example.org/apps/demo/web/"
    })
    void shouldRejectTargetsThatNameAnotherDestination(String target) {

        assertInstanceOf(RouteParser.Invalid.class, RouteParser.parse(URI.create(target)));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/apps/demo/web/..", "/apps/demo/web/../other", "/apps/demo/web/./a",
            "/apps/demo/web/%2e%2e/x", "/apps/demo/web/%2E%2E", "/apps/demo/web/.%2e/x",
            "/apps/demo/web/%2e./x", "/apps/demo/web/a/%2e"
    })
    void shouldRejectDotSegments(String target) {

        assertInstanceOf(RouteParser.Invalid.class, RouteParser.parse(URI.create(target)));
    }

    @Test
    void shouldAllowDotsInsideSegments() {

        assertEquals("/files/v1.2/app..js", routed("/apps/demo/web/files/v1.2/app..js").upstreamPath());
    }

    @Test
    void shouldRejectMissingTarget() {

        assertInstanceOf(RouteParser.Invalid.class, RouteParser.parse(null));
    }

    @Test
    void shouldValidateRouteKeyDirectly() {

        assertThrows(IllegalArgumentException.class, () -> new RouteKey("demo", ""));
        assertThrows(IllegalArgumentException.class, () -> new RouteKey(null, "web"));
        assertEquals("demo/web", new RouteKey("demo", "web").toString());
    }

    @Test
    void shouldOrderRouteKeysByProjectThenApplication() {

        RouteKey a = new RouteKey("alpha", "web");
        RouteKey b = new RouteKey("beta", "api");
        RouteKey c = new RouteKey("beta", "web");

        assertEquals(-1, Integer.signum(a.compareTo(b)));
        assertEquals(-1, Integer.signum(b.compareTo(c)));
        assertEquals(0, c.compareTo(new RouteKey("beta", "web")));
    }

    @Test
    void shouldRequireUpstreamPathWithSlash() {

        assertThrows(IllegalArgumentException.class,
                () -> new RoutedRequest(new RouteKey("demo", "web"), "x", null));
    }
}
