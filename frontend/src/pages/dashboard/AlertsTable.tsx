import Box from '@cloudscape-design/components/box';
import Header from '@cloudscape-design/components/header';
import StatusIndicator from '@cloudscape-design/components/status-indicator';
import Table from '@cloudscape-design/components/table';

import type { Alert, AlertKind, OverviewResponse } from '../../api/types';
import { RouterLink } from '../../components/RouterLink';
import { dateTime } from '../../format';

/** What each alert kind means for the operator (ADR-241). */
export const ALERT_TEXT: Record<AlertKind, string> = {
  NODE_UNREACHABLE: 'Node unreachable',
  NODE_SUSPECT: 'Node missed heartbeats',
  NODE_RECONCILIATION_REQUIRED: 'Node waits for reconciliation',
  WORKLOAD_NOT_RUNNING: 'Deployment not running',
  COMMAND_FAILED: 'Command failed or expired',
  DATABASE_FAILED: 'Managed database failed',
};

/** Alerts derived from the stored state, most severe and newest first. */
export function AlertsTable({ overview, loading }: { overview: OverviewResponse | null; loading: boolean }) {
  const alerts = overview?.alerts ?? [];
  const total = overview?.alertsTotal ?? 0;

  return (
    <Table<Alert>
      header={
        <Header
          variant="h2"
          counter={overview ? `(${total})` : undefined}
          description={
            total > alerts.length ? `The ${alerts.length} most severe and newest of ${total}` : undefined
          }
        >
          Alerts
        </Header>
      }
      items={alerts}
      loading={loading && !overview}
      loadingText="Loading alerts"
      trackBy={(alert) => `${alert.kind}|${alert.subjectId}`}
      columnDefinitions={[
        {
          id: 'severity',
          header: 'Severity',
          cell: (alert) => (
            <StatusIndicator type={alert.severity === 'ERROR' ? 'error' : 'warning'}>
              {alert.severity === 'ERROR' ? 'Error' : 'Warning'}
            </StatusIndicator>
          ),
        },
        { id: 'kind', header: 'Alert', cell: (alert) => ALERT_TEXT[alert.kind] ?? alert.kind },
        {
          id: 'subject',
          header: 'Subject',
          cell: (alert) =>
            alert.kind.startsWith('NODE_') ? (
              <RouterLink href={`/nodes/${alert.subjectId}`}>{alert.subject}</RouterLink>
            ) : (
              alert.subject
            ),
        },
        { id: 'since', header: 'Since', cell: (alert) => dateTime(alert.since) },
      ]}
      empty={
        <Box textAlign="center" color="inherit">
          <StatusIndicator type="success">No alerts</StatusIndicator>
        </Box>
      }
      variant="container"
    />
  );
}
