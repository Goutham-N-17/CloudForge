package com.cloudforge.broker.auth;

import com.cloudforge.broker.model.ResourceName;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Finds the principal of a bearer token.
 *
 * <p>The token is hashed and compared with the hash of the
 * administrator and of every client. Every comparison runs in
 * constant time and all of them run for every request, so the time
 * of an answer does not depend on which hash, if any, matched.
 */
public final class BrokerAuthenticator {

    /** Longest token that is hashed; longer headers are rejected first. */
    public static final int MAX_TOKEN_LENGTH = 512;

    private static final String SCHEME = "bearer ";

    private final Optional<TokenHash> adminHash;

    private final Map<ResourceName, TokenHash> clientHashes;

    public BrokerAuthenticator(Optional<TokenHash> adminHash, Map<ResourceName, TokenHash> clientHashes) {
        this.adminHash = Objects.requireNonNull(adminHash, "Administrator hash is required, empty when absent");
        this.clientHashes = Map.copyOf(new LinkedHashMap<>(
                Objects.requireNonNull(clientHashes, "Client hashes are required")));
    }

    /**
     * The principal of the Authorization header values of a request,
     * or none. Exactly one header with the Bearer scheme and a token of
     * visible ASCII characters is accepted.
     */
    public Optional<Principal> authenticate(List<String> authorizationHeaders) {

        if (authorizationHeaders == null || authorizationHeaders.size() != 1) {
            return Optional.empty();
        }

        Optional<String> token = bearerToken(authorizationHeaders.get(0));

        if (token.isEmpty()) {
            return Optional.empty();
        }

        TokenHash presented = TokenHash.of(token.get());

        Principal match = null;

        if (adminHash.isPresent() && adminHash.get().matches(presented)) {
            match = Principal.ADMIN;
        }

        for (Map.Entry<ResourceName, TokenHash> client : clientHashes.entrySet()) {
            if (client.getValue().matches(presented) && match == null) {
                match = new Principal.Client(client.getKey());
            }
        }

        return Optional.ofNullable(match);
    }

    static Optional<String> bearerToken(String header) {

        if (header == null
                || header.length() <= SCHEME.length()
                || header.length() > SCHEME.length() + MAX_TOKEN_LENGTH
                || !header.substring(0, SCHEME.length()).toLowerCase(Locale.ROOT).equals(SCHEME)) {
            return Optional.empty();
        }

        String token = header.substring(SCHEME.length());

        for (int index = 0; index < token.length(); index++) {
            char character = token.charAt(index);
            if (character < 0x21 || character > 0x7e) {
                return Optional.empty();
            }
        }

        return Optional.of(token);
    }
}
