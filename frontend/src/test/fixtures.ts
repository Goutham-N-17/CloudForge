import type {
  AuditEventPage,
  Deployment,
  DeploymentActivity,
  ManagedDatabasePage,
  NodeMetricSeries,
  NodePage,
  NodeResponse,
  OverviewResponse,
  ProjectPage,
  ProjectTokenList,
  StoragePool,
} from '../api/types';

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

export const DEPLOYMENT_ID = 'c3d4e5f6-0a1b-4c2d-8e3f-405162738495';
export const OLDER_DEPLOYMENT_ID = 'a1b2c3d4-0e1f-4a2b-9c3d-4e5f60718293';

/** A deployment as GET /api/v1/deployments/{id} answers it. */
export function deployment(overrides: Partial<Deployment> = {}): Deployment {
  return {
    deploymentId: DEPLOYMENT_ID,
    project: 'shop',
    application: 'web',
    releaseNumber: 2,
    image: 'nginx:alpine',
    cpuMillicores: 500,
    memoryMib: 256,
    hostPort: 18080,
    containerPort: 80,
    createdAt: '2026-12-29T09:00:00Z',
    workloadId: 'd4e5f6a7-1b2c-4d3e-9f40-516273849506',
    nodeId: NODE_A,
    desiredState: 'RUNNING',
    observedState: 'RUNNING',
    observedAt: '2026-12-29T09:00:20Z',
    lastOperation: {
      commandId: 'e5f6a7b8-2c3d-4e4f-a051-627384950617',
      type: 'WORKLOAD_START',
      status: 'SUCCEEDED',
      attempts: 1,
      errorCode: null,
      createdAt: '2026-12-29T09:00:00Z',
      completedAt: '2026-12-29T09:00:10Z',
    },
    ...overrides,
  };
}

export function activity(): DeploymentActivity {
  const base = {
    releaseNumber: null,
    image: null,
    commandId: null,
    commandType: null,
    commandStatus: null,
    attempts: null,
    errorCode: null,
    completedAt: null,
    observedState: null,
    source: null,
    exitCode: null,
  } as const;
  return {
    deploymentId: DEPLOYMENT_ID,
    entries: [
      { ...base, kind: 'STATE', occurredAt: '2026-12-29T09:00:20Z', observedState: 'RUNNING', source: 'STATUS_REPORT' },
      {
        ...base,
        kind: 'COMMAND',
        occurredAt: '2026-12-29T09:00:00Z',
        commandId: 'e5f6a7b8-2c3d-4e4f-a051-627384950617',
        commandType: 'WORKLOAD_START',
        commandStatus: 'SUCCEEDED',
        attempts: 1,
        completedAt: '2026-12-29T09:00:10Z',
      },
      { ...base, kind: 'RELEASE', occurredAt: '2026-12-29T09:00:00Z', releaseNumber: 2, image: 'nginx:alpine' },
      {
        ...base,
        kind: 'COMMAND',
        occurredAt: '2026-12-28T15:00:00Z',
        commandId: 'f6a7b8c9-3d4e-4f50-b162-738495061728',
        commandType: 'WORKLOAD_START',
        commandStatus: 'FAILED',
        attempts: 3,
        errorCode: 'IMAGE_PULL_FAILED',
        completedAt: '2026-12-28T15:01:00Z',
      },
      { ...base, kind: 'RELEASE', occurredAt: '2026-12-28T15:00:00Z', releaseNumber: 1, image: 'nginx:1.27' },
    ],
  };
}

export function projectPage(): ProjectPage {
  return {
    projects: [
      { name: 'blog', createdAt: '2026-12-27T08:00:00Z', applications: 1, deployments: 1, runningDeployments: 0, managedDatabases: 0 },
      { name: 'shop', createdAt: '2026-12-28T08:00:00Z', applications: 2, deployments: 4, runningDeployments: 3, managedDatabases: 1 },
    ],
    nextAfter: null,
  };
}

export const DATABASE_ID = '9b2d4f61-0c3e-4a7b-8f15-2e6a9c0d1b34';

export function databasePage(): ManagedDatabasePage {
  const base = {
    project: 'shop',
    errorCode: null,
    createdAt: '2026-12-28T08:00:00Z',
    updatedAt: '2026-12-28T08:01:00Z',
    deletedAt: null,
    credentialsIssuedAt: null,
  };
  return {
    databases: [
      { ...base, databaseId: DATABASE_ID, name: 'orders', status: 'READY', storageBytes: 67108864, readyAt: '2026-12-28T08:01:00Z' },
      { ...base, databaseId: '1c2d3e4f-5a6b-4c7d-8e9f-0a1b2c3d4e5f', name: 'events', status: 'FAILED', storageBytes: 33554432, errorCode: 'PROVISIONING_FAILED', readyAt: null },
      { ...base, databaseId: '2d3e4f5a-6b7c-4d8e-9f0a-1b2c3d4e5f60', name: 'old', status: 'DELETED', storageBytes: 33554432, readyAt: null, deletedAt: '2026-12-28T09:00:00Z' },
    ],
    nextAfter: null,
  };
}

export function storagePool(): StoragePool {
  return {
    pool: 'managed-postgres',
    backend: 'MANAGED_POSTGRES',
    capacityBytes: 107374182400,
    reservedBytes: 10737418240,
    availableBytes: 96636764160,
    usedBytes: 7930403,
    allocations: 2,
    unmeasured: 0,
    overReservation: [],
  };
}

export const TOKEN_ID = '6f0c2a54-8d1e-4c8a-9a51-3f4b2d7e9c10';
export const ISSUED_TOKEN = 'cfp_issued-token-value-for-tests';

export function tokenList(): ProjectTokenList {
  return {
    project: 'shop',
    tokens: [{ tokenId: TOKEN_ID, createdAt: '2026-12-28T08:00:00Z', expiresAt: '2027-01-27T08:00:00Z' }],
  };
}

export function auditPage(): AuditEventPage {
  return {
    events: [
      {
        id: '3e4f5a6b-7c8d-4e9f-a0b1-c2d3e4f5a6b7',
        occurredAt: '2026-12-29T08:00:00Z',
        requestId: 'req-1',
        actorType: 'OPERATOR',
        actorId: null,
        project: 'shop',
        action: 'PROJECT_TOKEN_ISSUE',
        resourceId: TOKEN_ID,
        outcome: 'SUCCEEDED',
        reason: null,
      },
      {
        id: '4f5a6b7c-8d9e-4f0a-b1c2-d3e4f5a6b7c8',
        occurredAt: '2026-12-29T07:00:00Z',
        requestId: 'req-2',
        actorType: 'PROJECT',
        actorId: TOKEN_ID,
        project: 'shop',
        action: 'DATABASE_DELETE',
        resourceId: DATABASE_ID,
        outcome: 'DENIED',
        reason: 'CONFIRMATION_MISMATCH',
      },
    ],
    nextBefore: null,
  };
}
