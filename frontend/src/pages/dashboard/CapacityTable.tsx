import Header from '@cloudscape-design/components/header';
import ProgressBar from '@cloudscape-design/components/progress-bar';
import Table from '@cloudscape-design/components/table';

import type { NodeCapacity, OverviewResponse } from '../../api/types';
import { cores, mebibytes, percentOf, words } from '../../format';

/** Reservations of the deployments against the capacity of each node. */
export function CapacityTable({ overview, loading }: { overview: OverviewResponse | null; loading: boolean }) {
  const nodes = overview?.capacity ?? [];

  return (
    <Table<NodeCapacity>
      header={
        <Header
          variant="h2"
          counter={overview ? `(${nodes.length})` : undefined}
          description="Reserved by deployments against what each node offers"
        >
          Capacity
        </Header>
      }
      items={nodes}
      loading={loading && !overview}
      loadingText="Loading capacity"
      trackBy="nodeId"
      columnDefinitions={[
        { id: 'node', header: 'Node', cell: (node) => node.nodeName },
        { id: 'status', header: 'Status', cell: (node) => words(node.status) },
        {
          id: 'cpu',
          header: 'CPU reserved',
          cell: (node) => (
            <ProgressBar
              value={percentOf(node.cpuReservedMillicores, node.cpuCapacityMillicores)}
              additionalInfo={`${cores(node.cpuReservedMillicores)} of ${cores(node.cpuCapacityMillicores)}`}
              ariaLabel={`CPU reserved on ${node.nodeName}`}
            />
          ),
        },
        {
          id: 'memory',
          header: 'Memory reserved',
          cell: (node) => (
            <ProgressBar
              value={percentOf(node.memoryReservedMib, node.memoryCapacityMib)}
              additionalInfo={`${mebibytes(node.memoryReservedMib)} of ${mebibytes(node.memoryCapacityMib)}`}
              ariaLabel={`Memory reserved on ${node.nodeName}`}
            />
          ),
        },
      ]}
      empty="No nodes are registered"
      variant="container"
    />
  );
}
