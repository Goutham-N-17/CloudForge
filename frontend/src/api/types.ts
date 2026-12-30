/** Answers of the Control Plane that the dashboard reads. */

export interface HealthResponse {
  service: string;
  status: string;
  version: string;
  timestamp: string;
}

export type NodeStatus =
  | 'REGISTERING'
  | 'READY'
  | 'SUSPECT'
  | 'UNREACHABLE'
  | 'DRAINING'
  | 'DISABLED'
  | 'REMOVED';

export type CommandType = 'NO_OP' | 'WORKLOAD_START' | 'WORKLOAD_STOP' | 'WORKLOAD_RESTART';

export type AlertSeverity = 'ERROR' | 'WARNING';

export type AlertKind =
  | 'NODE_UNREACHABLE'
  | 'NODE_SUSPECT'
  | 'NODE_RECONCILIATION_REQUIRED'
  | 'WORKLOAD_NOT_RUNNING'
  | 'COMMAND_FAILED'
  | 'DATABASE_FAILED';

/** GET /api/v1/overview (ADR-241). */
export interface OverviewResponse {
  generatedAt: string;
  from: string;
  nodes: { total: number; ready: number; suspect: number; unreachable: number; other: number };
  deployments: { total: number; running: number; notRunning: number; stopped: number };
  projects: number;
  managedDatabases: { total: number; ready: number; failed: number };
  capacity: NodeCapacity[];
  commandsPerDay: DailyCommands[];
  alerts: Alert[];
  alertsTotal: number;
}

export interface NodeCapacity {
  nodeId: string;
  nodeName: string;
  status: NodeStatus;
  cpuCapacityMillicores: number;
  cpuReservedMillicores: number;
  memoryCapacityMib: number;
  memoryReservedMib: number;
}

export interface DailyCommands {
  day: string;
  type: CommandType;
  count: number;
}

export interface Alert {
  severity: AlertSeverity;
  kind: AlertKind;
  subjectId: string;
  subject: string;
  since: string;
}

/** GET /api/v1/nodes/{nodeId}/metrics. */
export interface NodeMetricSeries {
  nodeId: string;
  from: string;
  to: string;
  truncated: boolean;
  samples: MetricSample[];
}

export interface MetricSample {
  sampledAt: string;
  cpuUsagePercent: number;
  cpuCapacityMillicores: number;
  memoryUsedMib: number;
  memoryCapacityMib: number;
  diskFreeMib: number | null;
  diskCapacityMib: number | null;
  runningWorkloads: number;
}

/** GET /api/v1/nodes/{nodeId} and each node of the list (ADR-055). */
export interface NodeResponse {
  nodeId: string;
  nodeName: string;
  hostname: string | null;
  platform: string | null;
  architecture: string | null;
  osVersion: string | null;
  agentVersion: string | null;
  cpuCapacityMillicores: number;
  memoryCapacityMib: number;
  diskCapacityMib: number | null;
  cpuUsagePercent: number | null;
  memoryUsedMib: number | null;
  diskFreeMib: number | null;
  runningWorkloads: number | null;
  status: NodeStatus;
  registrationEpoch: number;
  lastHeartbeatSequence: number;
  lastHeartbeatAt: string | null;
  statusChangedAt: string;
  lastInventoryAt: string | null;
  reconciliationRequired: boolean;
  schedulable: boolean;
  createdAt: string;
  updatedAt: string;
  removedAt: string | null;
}

/** GET /api/v1/nodes. */
export interface NodePage {
  nodes: NodeResponse[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
  hasNext: boolean;
  hasPrevious: boolean;
}
