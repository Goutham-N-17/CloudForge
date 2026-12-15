package com.cloudforge.controlplane.deployment.dto;

import com.cloudforge.common.workload.ImageReference;
import com.cloudforge.common.workload.PortMapping;
import com.cloudforge.common.workload.ResourceLimits;
import com.cloudforge.controlplane.deployment.entity.ResourceName;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;

/**
 * Validated request to run one container of an application.
 *
 * @param port published port, or null for none
 */
public record DeploymentRequest(
        UUID idempotencyKey,
        String projectName,
        String applicationName,
        ImageReference image,
        ResourceLimits limits,
        PortMapping port
) {

    public DeploymentRequest {
        Objects.requireNonNull(idempotencyKey, "idempotencyKey");
        ResourceName.require(projectName);
        ResourceName.require(applicationName);
        Objects.requireNonNull(image, "image");
        Objects.requireNonNull(limits, "limits");
    }

    /**
     * Returns a digest of everything except the key, so that a
     * key used for different content can be recognized.
     */
    public String fingerprint() {

        String canonical = String.join(
                "\n",
                "v1",
                projectName,
                applicationName,
                image.value(),
                Integer.toString(limits.cpuMillicores()),
                Long.toString(limits.memoryMib()),
                port == null
                        ? "-"
                        : port.hostPort() + ":"
                                + port.containerPort()
        );

        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(
                            canonical.getBytes(
                                    StandardCharsets.UTF_8
                            )
                    )
            );
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(
                    "SHA-256 is required",
                    exception
            );
        }
    }
}
