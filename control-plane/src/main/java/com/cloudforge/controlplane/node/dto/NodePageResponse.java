
package com.cloudforge.controlplane.node.dto;

import com.cloudforge.controlplane.node.entity.Node;

import org.springframework.data.domain.Page;

import java.util.List;
import java.util.Objects;

public record NodePageResponse(

        List<NodeQueryResponse> nodes,

        int page,

        int size,

        long totalElements,

        int totalPages,

        boolean hasNext,

        boolean hasPrevious

) {

    public NodePageResponse {

        Objects.requireNonNull(
                nodes,
                "Node list is required"
        );

        nodes = List.copyOf(nodes);

        if (page < 0) {

            throw new IllegalArgumentException(
                    "Page number must not be negative"
            );
        }

        if (size <= 0) {

            throw new IllegalArgumentException(
                    "Page size must be positive"
            );
        }

        if (totalElements < 0 || totalPages < 0) {

            throw new IllegalArgumentException(
                    "Pagination totals must not be negative"
            );
        }

        if (nodes.size() > size) {

            throw new IllegalArgumentException(
                    "Node count exceeds page size"
            );
        }

        if (nodes.size() > totalElements) {

            throw new IllegalArgumentException(
                    "Node count exceeds total elements"
            );
        }
    }


    public static NodePageResponse from(Page<Node> nodePage) {

        Objects.requireNonNull(
                nodePage,
                "Node page is required"
        );

        List<NodeQueryResponse> nodes =
                nodePage.getContent()
                        .stream()
                        .map(NodeQueryResponse::from)
                        .toList();

        return new NodePageResponse(

                nodes,

                nodePage.getNumber(),

                nodePage.getSize(),

                nodePage.getTotalElements(),

                nodePage.getTotalPages(),

                nodePage.hasNext(),

                nodePage.hasPrevious()
        );
    }
}
