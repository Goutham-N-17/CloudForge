package com.cloudforge.controlplane.node.repository;

import com.cloudforge.controlplane.node.entity.NodeMetric;

import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface NodeMetricRepository
        extends JpaRepository<NodeMetric, Long> {

    // ========================================================
    // A. Latest metric sample
    // ========================================================

    Optional<NodeMetric>
            findFirstByNode_IdOrderBySampledAtDescIdDesc(
                    UUID nodeId
            );

    // ========================================================
    // B. Historical metric retrieval
    // ========================================================

    Slice<NodeMetric>
            findByNode_IdOrderBySampledAtDescIdDesc(
                    UUID nodeId,
                    Pageable pageable
            );

    @Query("""
            SELECT m
            FROM NodeMetric m
            WHERE m.node.id = :nodeId
              AND m.sampledAt >= :from
              AND m.sampledAt < :to
            ORDER BY m.sampledAt ASC, m.id ASC
            """)
    Slice<NodeMetric> findMetricsInTimeRange(
            @Param("nodeId") UUID nodeId,
            @Param("from") Instant from,
            @Param("to") Instant to,
            Pageable pageable
    );

    // ========================================================
    // C. Heartbeat sample identification
    // ========================================================

    boolean existsByNode_IdAndRegistrationEpochAndHeartbeatSequence(
            UUID nodeId,
            long registrationEpoch,
            long heartbeatSequence
    );

    Optional<NodeMetric>
            findByNode_IdAndRegistrationEpochAndHeartbeatSequence(
                    UUID nodeId,
                    long registrationEpoch,
                    long heartbeatSequence
            );

    // ========================================================
    // D. Metric statistics
    // ========================================================

    long countByNode_Id(UUID nodeId);

    long countBySampledAtBefore(Instant cutoff);

    // ========================================================
    // E. Batched metric retention cleanup
    // ========================================================

    @Modifying
    @Query(
            value = """
                    WITH expired_metrics AS (
                        SELECT id
                        FROM node_metrics
                        WHERE sampled_at < :cutoff
                        ORDER BY sampled_at ASC, id ASC
                        LIMIT :batchSize
                    )
                    DELETE FROM node_metrics
                    WHERE id IN (
                        SELECT id
                        FROM expired_metrics
                    )
                    """,
            nativeQuery = true
    )
    int deleteExpiredMetricsBatch(
            @Param("cutoff") Instant cutoff,
            @Param("batchSize") int batchSize
    );
}