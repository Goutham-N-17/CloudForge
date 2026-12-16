package com.cloudforge.controlplane.config;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Access of the gateway to its read API.
 *
 * @param tokenHash SHA-256 of the gateway token in lowercase
 *                  hexadecimal, or empty to refuse all requests
 */
@Validated
@ConfigurationProperties(prefix = "cloudforge.security.gateway")
public record GatewayProperties(

        @NotNull
        @Pattern(regexp = "|[0-9a-f]{64}")
        String tokenHash

) {
}
