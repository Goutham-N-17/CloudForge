import StatusIndicator, { type StatusIndicatorProps } from '@cloudscape-design/components/status-indicator';

import type { DatabaseStatus as Status } from '../api/types';
import { words } from '../format';

const TYPES: Record<Status, StatusIndicatorProps.Type> = {
  REQUESTED: 'pending',
  PROVISIONING: 'in-progress',
  READY: 'success',
  FAILED: 'error',
  DELETING: 'in-progress',
  DELETED: 'stopped',
};

export function DatabaseStatus({ status }: { status: Status }) {
  return <StatusIndicator type={TYPES[status] ?? 'info'}>{words(status)}</StatusIndicator>;
}
