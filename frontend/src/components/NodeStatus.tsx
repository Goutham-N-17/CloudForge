import StatusIndicator, { type StatusIndicatorProps } from '@cloudscape-design/components/status-indicator';

import type { NodeStatus as Status } from '../api/types';
import { words } from '../format';

const TYPES: Record<Status, StatusIndicatorProps.Type> = {
  REGISTERING: 'pending',
  READY: 'success',
  SUSPECT: 'warning',
  UNREACHABLE: 'error',
  DRAINING: 'in-progress',
  DISABLED: 'stopped',
  REMOVED: 'stopped',
};

/** The status of a node with its icon; the word always goes with it. */
export function NodeStatus({ status }: { status: Status }) {
  return <StatusIndicator type={TYPES[status] ?? 'info'}>{words(status)}</StatusIndicator>;
}

export const NODE_STATUSES: Status[] = [
  'READY',
  'SUSPECT',
  'UNREACHABLE',
  'REGISTERING',
  'DRAINING',
  'DISABLED',
  'REMOVED',
];
