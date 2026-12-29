import Box from '@cloudscape-design/components/box';
import ColumnLayout from '@cloudscape-design/components/column-layout';
import Container from '@cloudscape-design/components/container';
import ContentLayout from '@cloudscape-design/components/content-layout';
import Header from '@cloudscape-design/components/header';
import StatusIndicator from '@cloudscape-design/components/status-indicator';

import type { HealthResponse } from '../api/types';
import { useApiGet } from '../api/useApiGet';
import { Shell } from '../layout/Shell';

/** The landing page; its panels grow with the dashboard tasks. */
export function Dashboard() {
  const health = useApiGet<HealthResponse>('/api/v1/health');

  return (
    <Shell breadcrumbs={[{ text: 'Dashboard', href: '/' }]}>
      <ContentLayout header={<Header variant="h1">Dashboard</Header>}>
        <Container header={<Header variant="h2">Service health</Header>}>
          <ColumnLayout columns={3} variant="text-grid">
            <div>
              <Box variant="awsui-key-label">Control Plane</Box>
              {health.loading && !health.data ? (
                <StatusIndicator type="loading">Checking</StatusIndicator>
              ) : health.data?.status === 'UP' ? (
                <StatusIndicator type="success">Operating normally</StatusIndicator>
              ) : (
                <StatusIndicator type="error">
                  {health.error?.message ?? 'Not answering'}
                </StatusIndicator>
              )}
            </div>
            <div>
              <Box variant="awsui-key-label">Version</Box>
              <div>{health.data?.version ?? '-'}</div>
            </div>
            <div>
              <Box variant="awsui-key-label">Checked at</Box>
              <div>
                {health.data ? new Date(health.data.timestamp).toLocaleString() : '-'}
              </div>
            </div>
          </ColumnLayout>
        </Container>
      </ContentLayout>
    </Shell>
  );
}
