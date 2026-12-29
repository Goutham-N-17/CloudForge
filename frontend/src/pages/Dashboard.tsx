import Alert from '@cloudscape-design/components/alert';
import Button from '@cloudscape-design/components/button';
import ContentLayout from '@cloudscape-design/components/content-layout';
import Grid from '@cloudscape-design/components/grid';
import Header from '@cloudscape-design/components/header';
import SpaceBetween from '@cloudscape-design/components/space-between';
import { useMemo, useState } from 'react';

import type { HealthResponse, NodeMetricSeries, OverviewResponse } from '../api/types';
import { useApiGet } from '../api/useApiGet';
import { useApiGetAll } from '../api/useApiGetAll';
import { clockTime } from '../format';
import { Shell } from '../layout/Shell';
import { useRefresh } from '../useRefresh';
import { AlertsTable } from './dashboard/AlertsTable';
import { CapacityTable } from './dashboard/CapacityTable';
import { CommandsChart } from './dashboard/CommandsChart';
import { CpuChart, MAX_CHART_NODES } from './dashboard/CpuChart';
import { PlatformHealth, PlatformOverview } from './dashboard/OverviewPanels';
import { cpuSeries } from './dashboard/series';

export function metricsPath(nodeId: string, minutes: number): string {
  return `/api/v1/nodes/${encodeURIComponent(nodeId)}/metrics?minutes=${minutes}&limit=2000`;
}

/**
 * The landing page: counters, health, commands per day, CPU use by
 * node, alerts and capacity, read again every minute.
 */
export function Dashboard() {
  const [days, setDays] = useState(14);
  const [minutes, setMinutes] = useState(60);
  const { tick, at, refresh } = useRefresh();
  const health = useApiGet<HealthResponse>('/api/v1/health', tick);
  const overview = useApiGet<OverviewResponse>(`/api/v1/overview?days=${days}`, tick);

  const charted = useMemo(
    // The overview lists the nodes that are not removed, by name.
    () => (overview.data?.capacity ?? []).slice(0, MAX_CHART_NODES),
    [overview.data],
  );
  const paths = useMemo(() => charted.map((node) => metricsPath(node.nodeId, minutes)), [charted, minutes]);
  const metrics = useApiGetAll<NodeMetricSeries>(paths, tick);
  const byNode = useMemo(() => {
    const map = new Map<string, NodeMetricSeries>();
    charted.forEach((node, index) => {
      const series = metrics.data.get(paths[index] ?? '');
      if (series) {
        map.set(node.nodeId, series);
      }
    });
    return map;
  }, [charted, paths, metrics.data]);

  return (
    <Shell breadcrumbs={[{ text: 'Dashboard', href: '/' }]}>
      <ContentLayout
        header={
          <Header
            variant="h1"
            description={`Updated at ${clockTime(at)}; refreshes every minute`}
            actions={
              <Button iconName="refresh" ariaLabel="Refresh" onClick={refresh} loading={overview.loading}>
                Refresh
              </Button>
            }
          >
            Dashboard
          </Header>
        }
      >
        <SpaceBetween size="l">
          {overview.error && (
            <Alert type="error" header="The overview could not be read">
              {overview.error.message}
            </Alert>
          )}
          <Grid gridDefinition={[{ colspan: { default: 12, l: 8 } }, { colspan: { default: 12, l: 4 } }]}>
            <PlatformOverview overview={overview.data} />
            <PlatformHealth health={health} overview={overview.data} />
          </Grid>
          <Grid gridDefinition={[{ colspan: { default: 12, l: 6 } }, { colspan: { default: 12, l: 6 } }]}>
            <CommandsChart
              overview={overview.data}
              error={overview.error}
              loading={overview.loading}
              days={days}
              onDaysChange={setDays}
              onRetry={overview.reload}
            />
            <CpuChart
              series={cpuSeries(charted, byNode)}
              nodesTotal={overview.data?.nodes.total ?? 0}
              error={metrics.error}
              loading={metrics.loading}
              minutes={minutes}
              onMinutesChange={setMinutes}
            />
          </Grid>
          <Grid gridDefinition={[{ colspan: { default: 12, l: 6 } }, { colspan: { default: 12, l: 6 } }]}>
            <AlertsTable overview={overview.data} loading={overview.loading} />
            <CapacityTable overview={overview.data} loading={overview.loading} />
          </Grid>
        </SpaceBetween>
      </ContentLayout>
    </Shell>
  );
}
