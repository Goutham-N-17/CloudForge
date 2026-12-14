package com.cloudforge.controlplane.workload.repository;

import com.cloudforge.controlplane.workload.entity.WorkloadEvent;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface WorkloadEventRepository
        extends JpaRepository<WorkloadEvent, Long> {

    List<WorkloadEvent> findByWorkloadIdOrderByIdDesc(
            UUID workloadId,
            Pageable pageable
    );
}
