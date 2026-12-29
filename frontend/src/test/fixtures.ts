import type { NodeMetricSeries, OverviewResponse } from '../api/types';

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
