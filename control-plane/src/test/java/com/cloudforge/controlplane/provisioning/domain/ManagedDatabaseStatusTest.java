package com.cloudforge.controlplane.provisioning.domain;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;

import static com.cloudforge.controlplane.provisioning.domain.ManagedDatabaseStatus.DELETED;
import static com.cloudforge.controlplane.provisioning.domain.ManagedDatabaseStatus.DELETING;
import static com.cloudforge.controlplane.provisioning.domain.ManagedDatabaseStatus.FAILED;
import static com.cloudforge.controlplane.provisioning.domain.ManagedDatabaseStatus.PROVISIONING;
import static com.cloudforge.controlplane.provisioning.domain.ManagedDatabaseStatus.READY;
import static com.cloudforge.controlplane.provisioning.domain.ManagedDatabaseStatus.REQUESTED;
import static org.assertj.core.api.Assertions.assertThat;

class ManagedDatabaseStatusTest {

    private static final Map<ManagedDatabaseStatus, Set<ManagedDatabaseStatus>>
            ALLOWED = Map.of(
                    REQUESTED, Set.of(PROVISIONING, DELETING),
                    PROVISIONING, Set.of(READY, FAILED),
                    READY, Set.of(DELETING),
                    FAILED, Set.of(DELETING),
                    // A deletion that cannot finish safely gives up.
                    DELETING, Set.of(DELETED, FAILED),
                    DELETED, Set.of()
            );

    @Test
    void shouldAllowOnlyTheDocumentedTransitions() {

        for (ManagedDatabaseStatus from
                : ManagedDatabaseStatus.values()) {
            for (ManagedDatabaseStatus to
                    : ManagedDatabaseStatus.values()) {

                assertThat(from.canBecome(to))
                        .as(from + " to " + to)
                        .isEqualTo(ALLOWED.get(from).contains(to));
            }
        }
    }

    @Test
    void shouldLeaveWorkOnlyInUnfinishedStates() {

        for (ManagedDatabaseStatus status
                : ManagedDatabaseStatus.values()) {

            assertThat(status.isPending())
                    .as(status.name())
                    .isEqualTo(Set.of(REQUESTED, PROVISIONING, DELETING)
                            .contains(status));
        }
    }
}
