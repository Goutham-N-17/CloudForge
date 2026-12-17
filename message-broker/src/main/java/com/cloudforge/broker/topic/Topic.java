package com.cloudforge.broker.topic;

import com.cloudforge.broker.auth.Principal;
import com.cloudforge.broker.model.ResourceName;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * A topic as it is stored in the topic metadata.
 *
 * <p>The internal identifier names the directory of the topic; the
 * name is chosen by the administrator and never used in a path. The
 * partition count is fixed when the topic is created.
 *
 * @param id         internal identifier, also the name of the topic directory
 * @param name       name of the topic
 * @param partitions number of partitions, numbered from 0
 * @param owner      the client that publishes to and reads the topic
 * @param createdAt  creation time, in milliseconds
 */
public record Topic(UUID id, ResourceName name, int partitions, ResourceName owner, Instant createdAt) {

    /** The most partitions a stored topic can have, whatever the configured limit. */
    public static final int MAX_PARTITIONS = 256;

    public Topic {

        Objects.requireNonNull(id, "Topic identifier is required");
        Objects.requireNonNull(name, "Topic name is required");
        Objects.requireNonNull(owner, "Topic owner is required");
        Objects.requireNonNull(createdAt, "Creation time is required");

        if (partitions < 1 || partitions > MAX_PARTITIONS) {
            throw new IllegalArgumentException("A topic has 1 to " + MAX_PARTITIONS + " partitions");
        }
    }

    /** Whether the principal may see the topic: the administrator or its owner. */
    public boolean isVisibleTo(Principal principal) {
        return switch (principal) {
            case Principal.Admin admin -> true;
            case Principal.Client client -> client.id().equals(owner);
        };
    }

    /** Whether a create request with these settings asks for this topic. */
    boolean hasSettings(int requestedPartitions, ResourceName requestedOwner) {
        return partitions == requestedPartitions && owner.equals(requestedOwner);
    }
}
