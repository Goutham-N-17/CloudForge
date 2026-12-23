package com.cloudforge.controlplane.auth.dto;

import java.util.UUID;

/**
 * An active project token: its ID and the project it belongs to.
 */
public record ProjectTokenIdentity(UUID tokenId, String project) {
}
