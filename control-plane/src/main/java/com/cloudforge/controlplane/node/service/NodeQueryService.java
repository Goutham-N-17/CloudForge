
package com.cloudforge.controlplane.node.service;

import com.cloudforge.common.enums.NodeStatus;

import com.cloudforge.controlplane.node.dto.NodePageResponse;
import com.cloudforge.controlplane.node.dto.NodeQueryResponse;

import com.cloudforge.controlplane.node.entity.Node;

import com.cloudforge.controlplane.node.exception.NodeQueryException;

import com.cloudforge.controlplane.node.repository.NodeRepository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
@Transactional(readOnly = true)
public class NodeQueryService {

    public static final int DEFAULT_PAGE = 0;

    public static final int DEFAULT_PAGE_SIZE = 20;

    public static final int MAX_PAGE_SIZE = 100;

    private static final Sort DEFAULT_SORT =
            Sort.by(
                    Sort.Order.desc("createdAt"),
                    Sort.Order.asc("id")
            );

    private final NodeRepository nodeRepository;


    public NodeQueryService(
            NodeRepository nodeRepository
    ) {

        this.nodeRepository = nodeRepository;
    }


    public NodeQueryResponse getNode(UUID nodeId) {

        if (nodeId == null) {

            throw new NodeQueryException(
                    NodeQueryException.Reason.INVALID_NODE_ID
            );
        }

        Node node = nodeRepository.findById(nodeId)
                .orElseThrow(
                        () -> new NodeQueryException(
                                NodeQueryException.Reason
                                        .NODE_NOT_FOUND
                        )
                );

        return NodeQueryResponse.from(node);
    }


    public NodePageResponse listNodes() {

        return listNodes(
                DEFAULT_PAGE,
                DEFAULT_PAGE_SIZE,
                null
        );
    }


    public NodePageResponse listNodes(
            int page,
            int size,
            NodeStatus status
    ) {

        validatePagination(page, size);

        Pageable pageable = PageRequest.of(
                page,
                size,
                DEFAULT_SORT
        );

        Page<Node> nodes;

        if (status == null) {

            nodes = nodeRepository.findByStatusNot(
                    NodeStatus.REMOVED,
                    pageable
            );

        } else {

            nodes = nodeRepository.findByStatus(
                    status,
                    pageable
            );
        }

        return NodePageResponse.from(nodes);
    }


    private void validatePagination(
            int page,
            int size
    ) {

        if (page < 0
                || size < 1
                || size > MAX_PAGE_SIZE) {

            throw new NodeQueryException(
                    NodeQueryException.Reason
                            .INVALID_PAGINATION
            );
        }

        long offset = (long) page * size;

        if (offset > Integer.MAX_VALUE) {

            throw new NodeQueryException(
                    NodeQueryException.Reason
                            .INVALID_PAGINATION
            );
        }
    }
}
