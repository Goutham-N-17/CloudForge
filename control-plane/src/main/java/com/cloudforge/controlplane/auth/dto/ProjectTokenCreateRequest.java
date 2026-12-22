package com.cloudforge.controlplane.auth.dto;

/**
 * HTTP body of a request for a project token.
 *
 * @param lifetimeDays days until the token expires
 */
public record ProjectTokenCreateRequest(Integer lifetimeDays) {
}
