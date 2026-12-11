package com.cloudforge.controlplane.command.service;

import com.cloudforge.controlplane.command.dto.CommandClaimRequest;
import com.cloudforge.controlplane.command.dto.CommandClaimResponse;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Public internal entry point for authenticated
 * command claiming.
 *
 * Command allocation must complete within an
 * independently committed database transaction.
 */
@Service
public class CommandClaimService {

    private final CommandClaimTransaction claimTransaction;

    public CommandClaimService(
            CommandClaimTransaction claimTransaction
    ) {

        this.claimTransaction =
                Objects.requireNonNull(claimTransaction);
    }

    /**
     * Claims at most one eligible command.
     *
     * An empty result indicates that no eligible
     * command was allocated.
     *
     * Must not be invoked inside an existing
     * database transaction.
     */
    @Transactional(
            propagation = Propagation.NEVER
    )
    public Optional<CommandClaimResponse> claim(
            UUID nodeId,
            String rawCredential,
            CommandClaimRequest request
    ) {

        Objects.requireNonNull(
                nodeId,
                "Target node ID is required"
        );

        Objects.requireNonNull(
                request,
                "Command claim request is required"
        );

        return claimTransaction.claim(
                nodeId,
                rawCredential,
                request
        );
    }
}