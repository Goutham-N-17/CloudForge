import Alert from '@cloudscape-design/components/alert';
import Box from '@cloudscape-design/components/box';
import Button from '@cloudscape-design/components/button';
import ColumnLayout from '@cloudscape-design/components/column-layout';
import Container from '@cloudscape-design/components/container';
import ContentLayout from '@cloudscape-design/components/content-layout';
import Grid from '@cloudscape-design/components/grid';
import Header from '@cloudscape-design/components/header';
import LineChart from '@cloudscape-design/components/line-chart';
import SegmentedControl from '@cloudscape-design/components/segmented-control';
import SpaceBetween from '@cloudscape-design/components/space-between';
import { useState, type ReactNode } from 'react';
import { useParams } from 'react-router-dom';

import type { NodeMetricSeries, NodeResponse } from '../api/types';
import { useApiGet } from '../api/useApiGet';
import { NodeStatus } from '../components/NodeStatus';
import { RouterLink } from '../components/RouterLink';
import { clockTime, cores, dateTime, mebibytes } from '../format';
import { Shell } from '../layout/Shell';
import { useRefresh } from '../useRefresh';
import { CHART_STRINGS } from './dashboard/chartStrings';
import { MINUTE_OPTIONS } from './dashboard/CpuChart';
import { metricsPath } from './Dashboard';

function Field({ label, children }: { label: string; children: ReactNode }) {
  return (
    <div>
      <Box variant="awsui-key-label">{label}</Box>
      <div>{children ?? '-'}</div>
    </div>
  );
}

function Details({ node }: { node: NodeResponse }) {
  return (
    <Container header={<Header variant="h2">Details</Header>}>
      <ColumnLayout columns={4} variant="text-grid" minColumnWidth={160}>
        <SpaceBetween size="l">
          <Field label="Status">
            <NodeStatus status={node.status} />
          </Field>
          <Field label="Takes deployments">{node.schedulable ? 'Yes' : 'No'}</Field>
          <Field label="Waits for reconciliation">{node.reconciliationRequired ? 'Yes' : 'No'}</Field>
        </SpaceBetween>
        <SpaceBetween size="l">
          <Field label="Hostname">{node.hostname}</Field>
          <Field label="Platform">
            {[node.platform, node.architecture].filter(Boolean).join(' / ') || null}
          </Field>
          <Field label="Operating system">{node.osVersion}</Field>
        </SpaceBetween>
        <SpaceBetween size="l">
          <Field label="CPU">{cores(node.cpuCapacityMillicores)}</Field>
          <Field label="Memory">{mebibytes(node.memoryCapacityMib)}</Field>
          <Field label="Disk">
            {node.diskCapacityMib === null
              ? null
              : `${node.diskFreeMib === null ? '-' : mebibytes(node.diskFreeMib)} free of ${mebibytes(node.diskCapacityMib)}`}
          </Field>
        </SpaceBetween>
        <SpaceBetween size="l">
          <Field label="Agent version">{node.agentVersion}</Field>
          <Field label="Last heartbeat">{dateTime(node.lastHeartbeatAt)}</Field>
          <Field label="Status since">{dateTime(node.statusChangedAt)}</Field>
          <Field label="Registered">{dateTime(node.createdAt)}</Field>
        </SpaceBetween>
      </ColumnLayout>
    </Container>
  );
}

function Chart({
  title,
  series,
  yDomain,
  format,
  empty,
  loading,
}: {
  title: string;
  series: { x: Date; y: number }[];
  yDomain: [number, number];
  format: (value: number) => string;
  empty: string;
  loading: boolean;
}) {
  return (
    <Container header={<Header variant="h2">{title}</Header>} fitHeight>
      <LineChart
        series={series.length ? [{ title, type: 'line', data: series, valueFormatter: format }] : []}
        xScaleType="time"
        xTickFormatter={clockTime}
        yDomain={yDomain}
        yTickFormatter={format}
        height={200}
        hideFilter
        hideLegend
        ariaLabel={`${title} over time`}
        i18nStrings={CHART_STRINGS}
        statusType={loading && series.length === 0 ? 'loading' : 'finished'}
        loadingText="Loading metrics"
        empty={
          <Box textAlign="center" color="inherit">
            {empty}
          </Box>
        }
      />
    </Container>
  );
}

/** One node: its details and the metrics its Agent reported. */
export function NodeDetail() {
  const { nodeId = '' } = useParams();
  const [minutes, setMinutes] = useState(60);
  const { tick, refresh } = useRefresh();
  const node = useApiGet<NodeResponse>(`/api/v1/nodes/${encodeURIComponent(nodeId)}`, tick);
  const metrics = useApiGet<NodeMetricSeries>(metricsPath(nodeId, minutes), tick);

  const name = node.data?.nodeName ?? 'Node';
  const samples = metrics.data?.samples ?? [];
  const memoryCapacity = Math.max(1, node.data?.memoryCapacityMib ?? samples[0]?.memoryCapacityMib ?? 1);

  // A malformed ID answers 400 and an unknown one 404: neither is a node.
  if (node.error?.status === 404 || node.error?.status === 400) {
    return (
      <Shell breadcrumbs={[{ text: 'Nodes', href: '/nodes' }, { text: 'Not found', href: `/nodes/${nodeId}` }]}>
        <Alert type="warning" header="Node not found">
          No node has this ID. <RouterLink href="/nodes">See all nodes</RouterLink>.
        </Alert>
      </Shell>
    );
  }

  return (
    <Shell breadcrumbs={[{ text: 'Nodes', href: '/nodes' }, { text: name, href: `/nodes/${nodeId}` }]}>
      <ContentLayout
        header={
          <Header
            variant="h1"
            description={node.data?.hostname ?? undefined}
            actions={
              <SpaceBetween direction="horizontal" size="xs">
                <SegmentedControl
                  label="Window shown"
                  selectedId={String(minutes)}
                  options={MINUTE_OPTIONS.map((option) => ({ id: String(option.minutes), text: option.text }))}
                  onChange={({ detail }) => setMinutes(Number(detail.selectedId))}
                />
                <Button iconName="refresh" ariaLabel="Refresh node" onClick={refresh} loading={node.loading} />
              </SpaceBetween>
            }
          >
            {name}
          </Header>
        }
      >
        <SpaceBetween size="l">
          {node.error && (
            <Alert type="error" header="The node could not be read">
              {node.error.message}
            </Alert>
          )}
          {metrics.error && (
            <Alert type="error" header="The metrics could not be read">
              {metrics.error.message}
            </Alert>
          )}
          {metrics.data?.truncated && (
            <Alert type="info">Only the newest {samples.length} samples of this window are shown.</Alert>
          )}
          {node.data && <Details node={node.data} />}
          <Grid gridDefinition={[{ colspan: { default: 12, m: 6 } }, { colspan: { default: 12, m: 6 } }]}>
            <Chart
              title="CPU use"
              series={samples.map((sample) => ({ x: new Date(sample.sampledAt), y: sample.cpuUsagePercent }))}
              yDomain={[0, 100]}
              format={(value) => `${Math.round(value * 10) / 10}%`}
              empty="No samples in this window"
              loading={metrics.loading}
            />
            <Chart
              title="Memory used"
              series={samples.map((sample) => ({ x: new Date(sample.sampledAt), y: sample.memoryUsedMib }))}
              yDomain={[0, memoryCapacity]}
              format={mebibytes}
              empty="No samples in this window"
              loading={metrics.loading}
            />
          </Grid>
          <Box variant="small" color="text-body-secondary">
            {samples.length} samples from {dateTime(metrics.data?.from)} to {dateTime(metrics.data?.to)}; the Agents
            report one a minute and the Control Plane keeps them for 7 days.
          </Box>
        </SpaceBetween>
      </ContentLayout>
    </Shell>
  );
}
