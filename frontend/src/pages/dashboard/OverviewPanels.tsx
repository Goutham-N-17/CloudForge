import Box from '@cloudscape-design/components/box';
import ColumnLayout from '@cloudscape-design/components/column-layout';
import Container from '@cloudscape-design/components/container';
import Header from '@cloudscape-design/components/header';
import SpaceBetween from '@cloudscape-design/components/space-between';
import StatusIndicator from '@cloudscape-design/components/status-indicator';

import type { ApiState } from '../../api/useApiGet';
import type { HealthResponse, OverviewResponse } from '../../api/types';

function Counter({ label, value, of }: { label: string; value: number | string; of?: number }) {
  return (
    <div>
      <Box variant="awsui-key-label">{label}</Box>
      <Box variant="awsui-value-large">
        {value}
        {of !== undefined && (
          <Box variant="span" color="text-body-secondary" fontSize="heading-m">
            {' '}
            / {of}
          </Box>
        )}
      </Box>
    </div>
  );
}

/** Counters of what the platform holds, like the counters of a console. */
export function PlatformOverview({ overview }: { overview: OverviewResponse | null }) {
  return (
    <Container
      header={
        <Header variant="h2" description="What the Control Plane manages now">
          Platform overview
        </Header>
      }
      fitHeight
    >
      <ColumnLayout columns={4} variant="text-grid" minColumnWidth={140}>
        <Counter label="Nodes ready" value={overview?.nodes.ready ?? '-'} of={overview?.nodes.total} />
        <Counter
          label="Deployments running"
          value={overview?.deployments.running ?? '-'}
          of={overview?.deployments.total}
        />
        <Counter label="Projects" value={overview?.projects ?? '-'} />
        <Counter
          label="Managed databases ready"
          value={overview?.managedDatabases.ready ?? '-'}
          of={overview?.managedDatabases.total}
        />
      </ColumnLayout>
    </Container>
  );
}

function Health({ label, count, word, type }: {
  label: string;
  count: number | undefined;
  word: string;
  type: 'error' | 'warning';
}) {
  return (
    <div>
      <Box variant="awsui-key-label">{label}</Box>
      {count === undefined ? (
        <StatusIndicator type="pending">Unknown</StatusIndicator>
      ) : count === 0 ? (
        <StatusIndicator type="success">None</StatusIndicator>
      ) : (
        <StatusIndicator type={type}>
          {count} {word}
        </StatusIndicator>
      )}
    </div>
  );
}

/** The Control Plane itself and what needs attention. */
export function PlatformHealth({
  health,
  overview,
}: {
  health: ApiState<HealthResponse>;
  overview: OverviewResponse | null;
}) {
  return (
    <Container header={<Header variant="h2">Service health</Header>} fitHeight>
      <SpaceBetween size="l">
        <ColumnLayout columns={2} variant="text-grid">
          <div>
            <Box variant="awsui-key-label">Control Plane</Box>
            {health.loading && !health.data ? (
              <StatusIndicator type="loading">Checking</StatusIndicator>
            ) : health.data?.status === 'UP' && !health.error ? (
              <StatusIndicator type="success">Operating normally</StatusIndicator>
            ) : (
              <StatusIndicator type="error">{health.error?.message ?? 'Not answering'}</StatusIndicator>
            )}
          </div>
          <div>
            <Box variant="awsui-key-label">Version</Box>
            <div>{health.data?.version ?? '-'}</div>
          </div>
        </ColumnLayout>
        <ColumnLayout columns={2} variant="text-grid">
          <Health
            label="Nodes unreachable or suspect"
            count={overview ? overview.nodes.unreachable + overview.nodes.suspect : undefined}
            word="nodes"
            type="error"
          />
          <Health
            label="Deployments not running"
            count={overview?.deployments.notRunning}
            word="deployments"
            type="warning"
          />
          <Health
            label="Managed databases failed"
            count={overview?.managedDatabases.failed}
            word="databases"
            type="error"
          />
          <Health label="Open alerts" count={overview?.alertsTotal} word="alerts" type="warning" />
        </ColumnLayout>
      </SpaceBetween>
    </Container>
  );
}
