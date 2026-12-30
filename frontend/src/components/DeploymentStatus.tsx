import StatusIndicator, { type StatusIndicatorProps } from '@cloudscape-design/components/status-indicator';

import type { Deployment } from '../api/types';

export interface DerivedStatus {
  type: StatusIndicatorProps.Type;
  text: string;
}

const ACTIVE = new Set(['PENDING', 'CLAIMED', 'RECONCILING']);
const FAILED = new Set(['FAILED', 'EXPIRED', 'CANCELLED']);

/**
 * One status from what the deployment should do, what its Agent last
 * reported and its last command. Only a report of the Agent sets the
 * observed state (ADR-241), so a start that succeeded is "Starting"
 * until the report arrives.
 */
export function deploymentStatus(deployment: Deployment): DerivedStatus {
  const operation = deployment.lastOperation;
  const observed = deployment.observedState;

  if (deployment.desiredState === 'STOPPED') {
    if (operation && FAILED.has(operation.status)) {
      return { type: 'error', text: 'Stop failed' };
    }
    if (observed === 'RUNNING' || (operation && ACTIVE.has(operation.status))) {
      return { type: 'in-progress', text: 'Stopping' };
    }
    return { type: 'stopped', text: 'Stopped' };
  }
  if (operation && ACTIVE.has(operation.status)) {
    return { type: 'in-progress', text: operation.type === 'WORKLOAD_RESTART' ? 'Restarting' : 'Starting' };
  }
  if (operation && FAILED.has(operation.status)) {
    return { type: 'error', text: 'Failed' };
  }
  if (observed === 'RUNNING') {
    return { type: 'success', text: 'Running' };
  }
  if (observed === null || (operation?.status === 'SUCCEEDED' && isAfter(operation.completedAt, deployment.observedAt))) {
    return { type: 'pending', text: 'Starting' };
  }
  return { type: 'warning', text: observed === 'EXITED' ? 'Exited' : 'Not running' };
}

function isAfter(value: string | null, other: string | null): boolean {
  if (!value) {
    return false;
  }
  return !other || new Date(value).getTime() > new Date(other).getTime();
}

export function DeploymentStatus({ deployment }: { deployment: Deployment }) {
  const status = deploymentStatus(deployment);
  return <StatusIndicator type={status.type}>{status.text}</StatusIndicator>;
}
