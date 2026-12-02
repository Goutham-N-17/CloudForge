
package com.cloudforge.controlplane.node.repository;

import com.cloudforge.controlplane.node.entity.Node;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;


@SpringBootTest
@ActiveProfiles("test")
@Transactional
class NodeHealthCandidateRepositoryTest {

    private static final Instant NOW =
            Instant.parse("2026-12-02T07:00:00Z");

    @Autowired
    private NodeRepository nodeRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;


    @BeforeEach
    void verifyTestDatabase() {

        assertEquals(
                "cloudforge_test",
                jdbcTemplate.queryForObject(
                        "SELECT current_database()",
                        String.class
                )
        );

        assertEquals(
                0L,
                nodeRepository.count(),
                "Expected an empty test nodes table"
        );
    }


    private Node createNode(long ageSeconds) {

        return nodeRepository.saveAndFlush(
                new Node(
                        "worker-" + UUID.randomUUID(),
                        "worker-host",
                        "linux",
                        "amd64",
                        null,
                        "0.1.0",
                        4000,
                        8192L,
                        100000L,
                        NOW.minusSeconds(ageSeconds)
                )
        );
    }


    private Node createReadyNode(long heartbeatAge) {

        Node node = createNode(heartbeatAge + 10);

        Instant heartbeatAt =
                NOW.minusSeconds(heartbeatAge);

        node.acceptHeartbeat(
                1L,
                1L,
                25.5,
                2048L,
                50000L,
                0,
                heartbeatAt
        );

        node.markReady(heartbeatAt);

        nodeRepository.flush();

        return node;
    }


    private List<UUID> candidates(
            UUID afterId,
            int batchSize
    ) {

        return nodeRepository
                .findHealthCheckCandidateIds(
                        NOW.minusSeconds(30),
                        NOW.minusSeconds(60),
                        afterId,
                        PageRequest.of(0, batchSize)
                );
    }


    @Test
    void shouldSelectOverdueRegisteringNodes() {

        Node recent = createNode(29);

        Node exact = createNode(30);

        Node overdue = createNode(60);

        var result = candidates(null, 100);

        assertFalse(result.contains(recent.getId()));

        assertTrue(result.contains(exact.getId()));

        assertTrue(result.contains(overdue.getId()));

        assertEquals(2, result.size());
    }


    @Test
    void shouldUseLatestHeartbeatInsteadOfRegistration() {

        Node recent = createReadyNode(29);

        Node overdue = createReadyNode(30);

        var result = candidates(null, 100);

        assertFalse(result.contains(recent.getId()));

        assertTrue(result.contains(overdue.getId()));

        assertEquals(1, result.size());
    }


    @Test
    void shouldSelectSuspectOnlyAtUnreachableThreshold() {

        Node recent = createReadyNode(59);

        recent.markSuspect(NOW.minusSeconds(29));

        Node overdue = createReadyNode(60);

        overdue.markSuspect(NOW.minusSeconds(30));

        nodeRepository.flush();

        var result = candidates(null, 100);

        assertFalse(result.contains(recent.getId()));

        assertTrue(result.contains(overdue.getId()));

        assertEquals(1, result.size());
    }


    @Test
    void shouldSelectOverdueSuspectWithoutHeartbeat() {

        Node node = createNode(60);

        node.markSuspect(NOW.minusSeconds(30));

        nodeRepository.flush();

        assertEquals(
                List.of(node.getId()),
                candidates(null, 100)
        );
    }


    @Test
    void shouldExcludeUnreachableAndAdministrativeStates() {

        Node unreachable = createNode(120);

        unreachable.markUnreachable(NOW);

        nodeRepository.flush();

        for (String status : List.of(
                "DRAINING",
                "DISABLED",
                "REMOVED"
        )) {

            Node node = createNode(120);

            jdbcTemplate.update(
                    """
                    UPDATE nodes
                    SET status = ?,
                        removed_at = CASE
                            WHEN ? = 'REMOVED'
                            THEN created_at
                            ELSE NULL
                        END
                    WHERE id = ?
                    """,
                    status,
                    status,
                    node.getId()
            );
        }

        assertTrue(candidates(null, 100).isEmpty());
    }


    @Test
    void shouldRespectBatchSizeAndCursor() {

        Set<UUID> expected = new HashSet<>();

        for (int i = 0; i < 7; i++) {

            expected.add(createNode(60).getId());
        }

        List<UUID> collected = new ArrayList<>();

        UUID cursor = null;

        for (int i = 0; i < 4; i++) {

            List<UUID> batch = candidates(cursor, 3);

            if (batch.isEmpty()) {

                break;
            }

            assertTrue(batch.size() <= 3);

            collected.addAll(batch);

            cursor = batch.get(batch.size() - 1);
        }

        assertEquals(7, collected.size());

        assertEquals(
                expected,
                new HashSet<>(collected)
        );

        assertTrue(candidates(cursor, 3).isEmpty());
    }


    @Test
    void shouldNotSkipCandidatesAfterStateChanges() {

        Set<UUID> expected = new HashSet<>();

        for (int i = 0; i < 5; i++) {

            expected.add(createNode(60).getId());
        }

        List<UUID> firstBatch = candidates(null, 2);

        assertEquals(2, firstBatch.size());

        for (UUID id : firstBatch) {

            Node node = nodeRepository.findById(id)
                    .orElseThrow();

            node.markUnreachable(NOW);
        }

        nodeRepository.flush();

        UUID cursor = firstBatch.get(
                firstBatch.size() - 1
        );

        List<UUID> remaining = candidates(cursor, 100);

        assertEquals(3, remaining.size());

        Set<UUID> processed = new HashSet<>(firstBatch);

        processed.addAll(remaining);

        assertEquals(expected, processed);
    }


    @Test
    void shouldReturnEmptyResultWhenNoNodesAreOverdue() {

        createNode(10);

        createReadyNode(20);

        assertTrue(candidates(null, 100).isEmpty());
    }
}
