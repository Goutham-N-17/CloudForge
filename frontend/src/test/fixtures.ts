import type { NodeMetricSeries, NodePage, NodeResponse, OverviewResponse } from '../api/types';

export const NODE_A = '0f8b6c2e-3a41-4d6b-9e1f-2a7c5d9e8b01';
export const NODE_B = '7d2e9a14-6b3c-4f85-a0d7-1c9e4b6f2a02';

/** An overview as the Control Plane answers it for 14 days. */
export function overview(overrides: Partial<OverviewResponse> = {}): OverviewResponse {
  return {
    generatedAt: '2026-12-29T10:15:00Z',
    from: '2026-12-16',
    nodes: { total: 2, ready: 1, suspect: 0, unreachable: 1, other: 0 },
    deployments: { total: 5, running: 3, notRunning: 1, stopped: 1 },
    projects: 2,
    managedDatabases: { total: 1, ready: 1, failed: 0 },
    capacity: [
      {
        nodeId: NODE_A,
        nodeName: 'node-a',
        status: 'READY',
        cpuCapacityMillicores: 4000,
        cpuReservedMillicores: 1500,
        memoryCapacityMib: 8192,
        memoryReservedMib: 2048,
      },
      {
        nodeId: NODE_B,
        nodeName: 'node-b',
        status: 'UNREACHABLE',
        cpuCapacityMillicores: 2000,
        cpuReservedMillicores: 0,
        memoryCapacityMib: 4096,
        memoryReservedMib: 0,
      },
    ],
    commandsPerDay: [
      { day: '2026-12-28', type: 'WORKLOAD_START', count: 4 },
      { day: '2026-12-28', type: 'WORKLOAD_STOP', count: 1 },
      { day: '2026-12-29', type: 'WORKLOAD_RESTART', count: 2 },
    ],
    alerts: [
      {
        severity: 'ERROR',
        kind: 'NODE_UNREACHABLE',
        subjectId: NODE_B,
        subject: 'node-b',
        since: '2026-12-29T09:00:00Z',
      },
      {
        severity: 'WARNING',
        kind: 'WORKLOAD_NOT_RUNNING',
        subjectId: '5a1c7e93-2d4b-4e86-b7f0-3e8a6c1d9f03',
        subject: 'shop/web',
        since: '2026-12-29T09:30:00Z',
      },
    ],
    alertsTotal: 2,
    ...overrides,
  };
}

/** Three samples of a node, oldest first. */
export function metrics(nodeId: string, cpu: number[] = [10, 20, 30.5]): NodeMetricSeries {
  return {
    nodeId,
    from: '2026-12-29T09:15:00Z',
    to: '2026-12-29T10:15:00Z',
    truncated: false,
    samples: cpu.map((value, index) => ({
      sampledAt: `2026-12-29T10:1${index}:00Z`,
      cpuUsagePercent: value,
      cpuCapacityMillicores: 4000,
      memoryUsedMib: 1024,
      memoryCapacityMib: 8192,
      diskFreeMib: 50000,
      diskCapacityMib: 100000,
      runningWorkloads: 2,
    })),
  };
}

/** A node as GET /api/v1/nodes/{nodeId} answers it. */
export function node(overrides: Partial<NodeResponse> = {}): NodeResponse {
  return {
    nodeId: NODE_A,
    nodeName: 'node-a',
    hostname: 'host-a.internal',
    platform: 'linux',
    architecture: 'amd64',
    osVersion: 'Ubuntu 24.04.1 LTS',
    agentVersion: '1.0.0',
    cpuCapacityMillicores: 4000,
    memoryCapacityMib: 8192,
    diskCapacityMib: 102400,
    cpuUsagePercent: 12.5,
    memoryUsedMib: 2048,
    diskFreeMib: 51200,
    runningWorkloads: 2,
    status: 'READY',
    registrationEpoch: 1,
    lastHeartbeatSequence: 42,
    lastHeartbeatAt: '2026-12-29T10:14:55Z',
    statusChangedAt: '2026-12-29T08:00:00Z',
    lastInventoryAt: '2026-12-29T10:14:00Z',
    reconciliationRequired: false,
    schedulable: true,
    createdAt: '2026-12-28T08:00:00Z',
    updatedAt: '2026-12-29T10:14:55Z',
    removedAt: null,
    ...overrides,
  };
}

export const NODE_B_RECORD = node({
  nodeId: NODE_B,
  nodeName: 'node-b',
  hostname: 'host-b.internal',
  status: 'UNREACHABLE',
  schedulable: false,
  cpuUsagePercent: null,
  memoryUsedMib: null,
  runningWorkloads: null,
});

/** A page of nodes as GET /api/v1/nodes answers it. */
export function nodePage(nodes: NodeResponse[], page = 0, totalElements = nodes.length): NodePage {
  const size = 20;
  const totalPages = Math.ceil(totalElements / size);
  return {
    nodes,
    page,
    size,
    totalElements,
    totalPages,
    hasNext: page + 1 < totalPages,
    hasPrevious: page > 0,
  };
}
