package com.cloudforge.gateway.proxy;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Headers that apply to one connection only and must not be forwarded
 * (RFC 9110, section 7.6.1), together with the headers that a
 * Connection header nominates.
 */
final class HopByHopHeaders {

    static final Set<String> NAMES = Set.of(
            "connection",
            "keep-alive",
            "proxy-authenticate",
            "proxy-authorization",
            "proxy-connection",
            "te",
            "trailer",
            "transfer-encoding",
            "upgrade"
    );

    private HopByHopHeaders() {
    }

    /**
     * The lowercase names that must not be forwarded: the hop-by-hop
     * headers, the given additional names and every name listed in the
     * Connection header values.
     */
    static Set<String> excluded(List<String> connectionValues, Set<String> additional) {

        Set<String> names = new HashSet<>(NAMES);
        names.addAll(additional);

        if (connectionValues != null) {
            for (String value : connectionValues) {
                if (value == null) {
                    continue;
                }
                for (String token : value.split(",")) {
                    String name = token.trim().toLowerCase(Locale.ROOT);
                    if (!name.isEmpty()) {
                        names.add(name);
                    }
                }
            }
        }

        return names;
    }

    static boolean isExcluded(String name, Set<String> excluded) {
        return excluded.contains(name.toLowerCase(Locale.ROOT));
    }
}
