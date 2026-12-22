package com.cloudforge.controlplane.provisioning.service;

import com.cloudforge.controlplane.provisioning.dto.ProvisioningOperation;
import com.cloudforge.controlplane.provisioning.server.ManagedServer;
import com.cloudforge.controlplane.provisioning.server.ManagedServerException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Service;

import java.util.Optional;

/**
 * Fulfils stored requests on the managed server.
 *
 * Any number of workers can run. The platform database gives each
 * attempt to one of them.
 */
@Service
public class ProvisioningWorker {

    static final int MAX_OPERATIONS_PER_CYCLE = 20;

    private static final Logger LOGGER = LoggerFactory.getLogger(
            ProvisioningWorker.class
    );

    private final ProvisioningTransaction transaction;

    private final ManagedServer server;

    /** Reason of the last failed check, logged when it changes. */
    private volatile String serverProblem;

    public ProvisioningWorker(
            ProvisioningTransaction transaction,
            ManagedServer server
    ) {
        this.transaction = transaction;
        this.server = server;
    }

    /**
     * Works on due requests, at most a fixed number of them.
     *
     * A server that cannot be used is noticed before a request is
     * taken, so waiting for it costs no attempt.
     *
     * @return number of attempts that were started
     */
    public int runOnce() {

        if (!transaction.hasWork() || !serverIsUsable()) {
            return 0;
        }

        for (int count = 0; count < MAX_OPERATIONS_PER_CYCLE; count++) {

            Optional<ProvisioningOperation> operation =
                    transaction.begin();

            if (operation.isEmpty()) {
                return count;
            }

            execute(operation.get());
        }

        return MAX_OPERATIONS_PER_CYCLE;
    }

    private void execute(ProvisioningOperation operation) {

        boolean owned;
        String outcome;

        try {
            if (operation.deletion()) {
                server.delete(operation.objects());
                outcome = "DELETED";
            } else {
                server.provision(operation.objects());
                outcome = "READY";
            }
            owned = transaction.succeed(operation);
        } catch (ManagedServerException failure) {
            owned = transaction.fail(operation, failure.getReason());
            outcome = failure.getMessage();
        }

        LOGGER.info(
                "Managed database {} attempt {}: {}{}",
                operation.databaseId(),
                operation.attempt(),
                outcome,
                owned ? "" : ", ignored because another attempt took over"
        );
    }

    private boolean serverIsUsable() {

        String problem = null;

        try {
            server.verify();
        } catch (ManagedServerException failure) {
            problem = failure.getMessage();
        }

        if (problem != null && !problem.equals(serverProblem)) {
            LOGGER.warn("Managed server cannot be used: {}", problem);
        } else if (problem == null && serverProblem != null) {
            LOGGER.info("Managed server can be used again");
        }

        serverProblem = problem;

        return problem == null;
    }
}
