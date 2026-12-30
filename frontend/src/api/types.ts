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

export type DesiredState = 'RUNNING' | 'STOPPED';
export type ObservedState = 'ABSENT' | 'CREATED' | 'RUNNING' | 'EXITED';
export type CommandStatus =
  | 'PENDING'
  | 'CLAIMED'
  | 'SUCCEEDED'
  | 'FAILED'
  | 'RECONCILING'
  | 'CANCELLED'
  | 'EXPIRED';

/** GET /api/v1/deployments/{deploymentId} and each deployment of the list. */
export interface Deployment {
  deploymentId: string;
  project: string;
  application: string;
  releaseNumber: number;
  image: string;
  cpuMillicores: number;
  memoryMib: number;
  hostPort: number | null;
  containerPort: number | null;
  createdAt: string;
  workloadId: string;
  nodeId: string | null;
  desiredState: DesiredState;
  observedState: ObservedState | null;
  observedAt: string | null;
  lastOperation: Operation | null;
}

export interface Operation {
  commandId: string;
  type: CommandType;
  status: CommandStatus;
  attempts: number;
  errorCode: string | null;
  createdAt: string;
  completedAt: string | null;
}

/** GET /api/v1/deployments. */
export interface DeploymentPage {
  deployments: Deployment[];
  nextBefore: string | null;
}

/** GET /api/v1/deployments/{deploymentId}/activity. */
export interface DeploymentActivity {
  deploymentId: string;
  entries: ActivityEntry[];
}

export interface ActivityEntry {
  kind: 'RELEASE' | 'COMMAND' | 'STATE';
  occurredAt: string;
  releaseNumber: number | null;
  image: string | null;
  commandId: string | null;
  commandType: CommandType | null;
  commandStatus: CommandStatus | null;
  attempts: number | null;
  errorCode: string | null;
  completedAt: string | null;
  observedState: ObservedState | null;
  source: 'STATUS_REPORT' | 'INVENTORY' | null;
  exitCode: number | null;
}

/** GET /api/v1/projects. */
export interface ProjectPage {
  projects: ProjectSummary[];
  nextAfter: string | null;
}

export interface ProjectSummary {
  name: string;
  createdAt: string;
  applications: number;
  deployments: number;
  runningDeployments: number;
  managedDatabases: number;
}

/** POST /api/v1/deployments. */
export interface DeploymentCreate {
  project: string;
  application: string;
  image: string;
  cpuMillicores: number;
  memoryMib: number;
  hostPort?: number;
  containerPort?: number;
}

export type DatabaseStatus = 'REQUESTED' | 'PROVISIONING' | 'READY' | 'FAILED' | 'DELETING' | 'DELETED';

/** A managed database; no answer of a list carries a credential. */
export interface ManagedDatabase {
  databaseId: string;
  project: string;
  name: string;
  status: DatabaseStatus;
  storageBytes: number;
  errorCode: string | null;
  createdAt: string;
  updatedAt: string;
  readyAt: string | null;
  deletedAt: string | null;
  credentialsIssuedAt: string | null;
}

/** GET /api/v1/projects/{project}/databases. */
export interface ManagedDatabasePage {
  databases: ManagedDatabase[];
  nextAfter: string | null;
}

/** GET /api/v1/provisioning/storage. */
export interface StoragePool {
  pool: string;
  backend: string;
  capacityBytes: number;
  reservedBytes: number;
  availableBytes: number;
  usedBytes: number;
  allocations: number;
  unmeasured: number;
  overReservation: { databaseId: string; project: string; name: string; requestedBytes: number; usedBytes: number; measuredAt: string }[];
}

/** GET /api/v1/projects/{project}/tokens. */
export interface ProjectTokenList {
  project: string;
  tokens: { tokenId: string; createdAt: string; expiresAt: string }[];
}

/** POST /api/v1/projects/{project}/tokens: the token is in this answer only. */
export interface IssuedProjectToken {
  tokenId: string;
  project: string;
  token: string;
  createdAt: string;
  expiresAt: string;
}

/** GET /api/v1/audit/events. */
export interface AuditEventPage {
  events: AuditEvent[];
  nextBefore: string | null;
}

export interface AuditEvent {
  id: string;
  occurredAt: string;
  requestId: string | null;
  actorType: string;
  actorId: string | null;
  project: string | null;
  action: string;
  resourceId: string | null;
  outcome: string;
  reason: string | null;
}
