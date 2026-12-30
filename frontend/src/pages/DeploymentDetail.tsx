import Alert from '@cloudscape-design/components/alert';
import Box from '@cloudscape-design/components/box';
import Button from '@cloudscape-design/components/button';
import ColumnLayout from '@cloudscape-design/components/column-layout';
import Container from '@cloudscape-design/components/container';
import ContentLayout from '@cloudscape-design/components/content-layout';
import Grid from '@cloudscape-design/components/grid';
import Header from '@cloudscape-design/components/header';
import Link from '@cloudscape-design/components/link';
import Modal from '@cloudscape-design/components/modal';
import ProgressBar from '@cloudscape-design/components/progress-bar';
import SegmentedControl from '@cloudscape-design/components/segmented-control';
import SpaceBetween from '@cloudscape-design/components/space-between';
import Table from '@cloudscape-design/components/table';
import Tabs from '@cloudscape-design/components/tabs';
import { useRef, useState, type ReactNode } from 'react';
import { useNavigate, useParams, useSearchParams } from 'react-router-dom';

import type { ActivityEntry, Deployment, DeploymentActivity, NodeMetricSeries, NodeResponse } from '../api/types';
import { newIdempotencyKey, useApiAction } from '../api/useApiAction';
import { useApiGet } from '../api/useApiGet';
import { ActivityFeed, describe } from '../components/ActivityFeed';
import { DeploymentForm, type DeploymentValues } from '../components/DeploymentForm';
import { DeploymentStatus } from '../components/DeploymentStatus';
import { MetricChart } from '../components/MetricChart';
import { ProjectDatabases } from '../components/ProjectDatabases';
import { ProjectTokens } from '../components/ProjectTokens';
import { RouterLink } from '../components/RouterLink';
import { cores, dateTime, mebibytes, percentOf, words } from '../format';
import { Shell } from '../layout/Shell';
import { useRefresh } from '../useRefresh';
import { MINUTE_OPTIONS } from './dashboard/CpuChart';
import { metricsPath } from './Dashboard';

export const TABS = ['overview', 'resources', 'deploy', 'metrics', 'activity', 'access', 'settings'] as const;
type Tab = (typeof TABS)[number];

export const ACTIVITY_LIMIT = 100;

function Field({ label, children }: { label: string; children: ReactNode }) {
  return (
    <div>
      <Box variant="awsui-key-label">{label}</Box>
      <div>{children ?? '-'}</div>
    </div>
  );
}

function port(deployment: Deployment): string | null {
  return deployment.hostPort ? `Host ${deployment.hostPort} → container ${deployment.containerPort}` : null;
}

function OverviewTab({
  deployment,
  activity,
  onShowActivity,
}: {
  deployment: Deployment;
  activity: ActivityEntry[];
  onShowActivity: () => void;
}) {
  return (
    <Grid gridDefinition={[{ colspan: { default: 12, m: 7 } }, { colspan: { default: 12, m: 5 } }]}>
      <SpaceBetween size="l">
        <Container header={<Header variant="h2">Application</Header>}>
          <ColumnLayout columns={2} variant="text-grid">
            <SpaceBetween size="l">
              <Field label="Status">
                <DeploymentStatus deployment={deployment} />
              </Field>
              <Field label="Release">{`v${deployment.releaseNumber}`}</Field>
              <Field label="Image">{deployment.image}</Field>
            </SpaceBetween>
            <SpaceBetween size="l">
              <Field label="Node">
                {deployment.nodeId ? (
                  <RouterLink href={`/nodes/${deployment.nodeId}`}>Open the node</RouterLink>
                ) : null}
              </Field>
              <Field label="Port">{port(deployment)}</Field>
              <Field label="Last reported">{dateTime(deployment.observedAt)}</Field>
            </SpaceBetween>
          </ColumnLayout>
        </Container>
        <Container header={<Header variant="h2">Formation</Header>}>
          <ColumnLayout columns={3} variant="text-grid">
            <Field label="CPU">{cores(deployment.cpuMillicores)}</Field>
            <Field label="Memory">{mebibytes(deployment.memoryMib)}</Field>
            <Field label="Should be">{words(deployment.desiredState)}</Field>
          </ColumnLayout>
        </Container>
      </SpaceBetween>
      <Container
        header={
          <Header
            variant="h2"
            actions={
              <Link onFollow={(event) => { event.preventDefault(); onShowActivity(); }} href="?tab=activity">
                All activity
              </Link>
            }
          >
            Latest activity
          </Header>
        }
        fitHeight
      >
        <ActivityFeed entries={activity.slice(0, 6)} />
      </Container>
    </Grid>
  );
}

function ResourcesTab({ deployment, node, tick }: { deployment: Deployment; node: NodeResponse | null; tick: number }) {
  return (
    <SpaceBetween size="l">
      <ProjectDatabases project={deployment.project} refresh={tick} />
      <Container
        header={
          <Header variant="h2" description="Reserved on the node for as long as the deployment may run">
            Reservation
          </Header>
        }
      >
        <ColumnLayout columns={2}>
          <ProgressBar
            label="CPU"
            value={node ? percentOf(deployment.cpuMillicores, node.cpuCapacityMillicores) : 0}
            additionalInfo={
              node
                ? `${cores(deployment.cpuMillicores)} of the ${cores(node.cpuCapacityMillicores)} of ${node.nodeName}`
                : cores(deployment.cpuMillicores)
            }
          />
          <ProgressBar
            label="Memory"
            value={node ? percentOf(deployment.memoryMib, node.memoryCapacityMib) : 0}
            additionalInfo={
              node
                ? `${mebibytes(deployment.memoryMib)} of the ${mebibytes(node.memoryCapacityMib)} of ${node.nodeName}`
                : mebibytes(deployment.memoryMib)
            }
          />
        </ColumnLayout>
      </Container>
      <Container header={<Header variant="h2">Placement</Header>}>
        <ColumnLayout columns={3} variant="text-grid">
          <Field label="Node">
            {deployment.nodeId ? (
              <RouterLink href={`/nodes/${deployment.nodeId}`}>{node?.nodeName ?? 'Open the node'}</RouterLink>
            ) : null}
          </Field>
          <Field label="Host">{node?.hostname}</Field>
          <Field label="Port">{port(deployment)}</Field>
        </ColumnLayout>
      </Container>
    </SpaceBetween>
  );
}

function MetricsTab({ deployment, node, tick }: { deployment: Deployment; node: NodeResponse | null; tick: number }) {
  const [minutes, setMinutes] = useState(60);
  const metrics = useApiGet<NodeMetricSeries>(deployment.nodeId ? metricsPath(deployment.nodeId, minutes) : null, tick);
  const samples = metrics.data?.samples ?? [];
  if (!deployment.nodeId) {
    return <Alert type="info">This deployment has no node.</Alert>;
  }
  return (
    <SpaceBetween size="l">
      <Header
        variant="h2"
        description={`The Agents report metrics per node, not per container: these are the metrics of ${node?.nodeName ?? 'the node'} that runs this deployment.`}
        actions={
          <SegmentedControl
            label="Window shown"
            selectedId={String(minutes)}
            options={MINUTE_OPTIONS.map((option) => ({ id: String(option.minutes), text: option.text }))}
            onChange={({ detail }) => setMinutes(Number(detail.selectedId))}
          />
        }
      >
        Node metrics
      </Header>
      {metrics.error && (
        <Alert type="error" header="The metrics could not be read">
          {metrics.error.message}
        </Alert>
      )}
      <Grid gridDefinition={[{ colspan: { default: 12, m: 6 } }, { colspan: { default: 12, m: 6 } }]}>
        <MetricChart
          title="CPU use"
          series={samples.map((sample) => ({ x: new Date(sample.sampledAt), y: sample.cpuUsagePercent }))}
          yDomain={[0, 100]}
          format={(value) => `${Math.round(value * 10) / 10}%`}
          empty="No samples in this window"
          loading={metrics.loading}
        />
        <MetricChart
          title="Memory used"
          series={samples.map((sample) => ({ x: new Date(sample.sampledAt), y: sample.memoryUsedMib }))}
          yDomain={[0, Math.max(1, node?.memoryCapacityMib ?? samples[0]?.memoryCapacityMib ?? 1)]}
          format={mebibytes}
          empty="No samples in this window"
          loading={metrics.loading}
        />
      </Grid>
    </SpaceBetween>
  );
}

function ActivityTab({ entries, loading }: { entries: ActivityEntry[]; loading: boolean }) {
  return (
    <Table<ActivityEntry>
      header={
        <Header variant="h2" counter={`(${entries.length})`} description={`The newest ${ACTIVITY_LIMIT} entries of the application`}>
          Activity
        </Header>
      }
      items={entries}
      loading={loading && entries.length === 0}
      loadingText="Loading activity"
      columnDefinitions={[
        { id: 'when', header: 'When', cell: (entry) => dateTime(entry.occurredAt) },
        { id: 'what', header: 'What', cell: (entry) => describe(entry).title },
        { id: 'detail', header: 'Detail', cell: (entry) => describe(entry).detail ?? '-' },
        { id: 'kind', header: 'Kind', cell: (entry) => words(entry.kind) },
      ]}
      empty="No activity yet"
    />
  );
}

type Operation = 'stop' | 'restart';

function SettingsTab({ deployment, onChanged }: { deployment: Deployment; onChanged: () => void }) {
  const action = useApiAction<Deployment>();
  const [confirming, setConfirming] = useState<Operation | null>(null);
  const keys = useRef<Partial<Record<Operation, string>>>({});

  async function run(operation: Operation) {
    // The same key until the operation succeeds, so a retry after a lost
    // answer is not a second operation.
    const key = (keys.current[operation] ??= newIdempotencyKey());
    const result = await action.run('POST', `/api/v1/deployments/${deployment.deploymentId}/${operation}`, {
      idempotencyKey: key,
    });
    setConfirming(null);
    if (result) {
      delete keys.current[operation];
      onChanged();
    }
  }

  return (
    <SpaceBetween size="l">
      {action.error && (
        <Alert type="error" header="The Control Plane refused the operation" dismissible onDismiss={action.clearError}>
          {action.error.message} ({action.error.code})
        </Alert>
      )}
      <Container header={<Header variant="h2">Operations</Header>}>
        <SpaceBetween size="m">
          <Box>
            Stopping keeps the deployment and frees its resources after the Agent reports the stop. Restarting
            restarts a running container, or starts a stopped one again where it fits.
          </Box>
          <SpaceBetween direction="horizontal" size="xs">
            <Button onClick={() => setConfirming('restart')} disabled={action.busy}>
              Restart
            </Button>
            <Button onClick={() => setConfirming('stop')} disabled={action.busy || deployment.desiredState === 'STOPPED'}>
              Stop
            </Button>
          </SpaceBetween>
        </SpaceBetween>
      </Container>
      <Container header={<Header variant="h2">Identifiers</Header>}>
        <ColumnLayout columns={3} variant="text-grid">
          <Field label="Deployment ID">{deployment.deploymentId}</Field>
          <Field label="Workload ID">{deployment.workloadId}</Field>
          <Field label="Created">{dateTime(deployment.createdAt)}</Field>
        </ColumnLayout>
      </Container>
      <Modal
        visible={confirming !== null}
        onDismiss={() => setConfirming(null)}
        header={confirming === 'stop' ? `Stop ${deployment.application}?` : `Restart ${deployment.application}?`}
        footer={
          <Box float="right">
            <SpaceBetween direction="horizontal" size="xs">
              <Button variant="link" onClick={() => setConfirming(null)}>
                Cancel
              </Button>
              <Button variant="primary" loading={action.busy} onClick={() => confirming && void run(confirming)}>
                {confirming === 'stop' ? 'Stop' : 'Restart'}
              </Button>
            </SpaceBetween>
          </Box>
        }
      >
        {confirming === 'stop'
          ? `The container of ${deployment.project}/${deployment.application} v${deployment.releaseNumber} stops and no longer serves requests.`
          : `The container of ${deployment.project}/${deployment.application} v${deployment.releaseNumber} restarts; requests fail while it starts.`}
      </Modal>
    </SpaceBetween>
  );
}

function valuesOf(deployment: Deployment): DeploymentValues {
  return {
    project: deployment.project,
    application: deployment.application,
    image: deployment.image,
    cpuMillicores: String(deployment.cpuMillicores),
    memoryMib: String(deployment.memoryMib),
    hostPort: deployment.hostPort ? String(deployment.hostPort) : '',
    containerPort: deployment.containerPort ? String(deployment.containerPort) : '',
  };
}

/** One deployment as an application page with tabs. */
export function DeploymentDetail() {
  const { deploymentId = '' } = useParams();
  const navigate = useNavigate();
  const [params, setParams] = useSearchParams();
  const tab: Tab = TABS.includes(params.get('tab') as Tab) ? (params.get('tab') as Tab) : 'overview';
  const { tick, refresh } = useRefresh();
  const id = encodeURIComponent(deploymentId);
  const deployment = useApiGet<Deployment>(`/api/v1/deployments/${id}`, tick);
  const activity = useApiGet<DeploymentActivity>(`/api/v1/deployments/${id}/activity?limit=${ACTIVITY_LIMIT}`, tick);
  const nodeId = deployment.data?.nodeId;
  const node = useApiGet<NodeResponse>(nodeId ? `/api/v1/nodes/${nodeId}` : null, tick);

  const data = deployment.data;
  const entries = activity.data?.entries ?? [];
  const nodeData = nodeId ? node.data : null;
  const title = data ? `${data.project}/${data.application}` : 'Deployment';

  if (deployment.error?.status === 404 || deployment.error?.status === 400) {
    return (
      <Shell breadcrumbs={[{ text: 'Deployments', href: '/deployments' }, { text: 'Not found', href: `/deployments/${id}` }]}>
        <Alert type="warning" header="Deployment not found">
          No deployment has this ID. <RouterLink href="/deployments">See all deployments</RouterLink>.
        </Alert>
      </Shell>
    );
  }

  function show(next: Tab) {
    setParams(next === 'overview' ? {} : { tab: next });
  }

  return (
    <Shell breadcrumbs={[{ text: 'Deployments', href: '/deployments' }, { text: title, href: `/deployments/${id}` }]}>
      <ContentLayout
        header={
          <Header
            variant="h1"
            description={data ? `Release v${data.releaseNumber} of ${data.image}` : undefined}
            actions={<Button iconName="refresh" ariaLabel="Refresh deployment" onClick={refresh} loading={deployment.loading} />}
          >
            {title}
          </Header>
        }
      >
        <SpaceBetween size="l">
          {deployment.error && (
            <Alert type="error" header="The deployment could not be read">
              {deployment.error.message}
            </Alert>
          )}
          {data && (
            <Tabs
              activeTabId={tab}
              onChange={({ detail }) => show(detail.activeTabId as Tab)}
              ariaLabel="Sections of the application"
              tabs={[
                {
                  id: 'overview',
                  label: 'Overview',
                  content: <OverviewTab deployment={data} activity={entries} onShowActivity={() => show('activity')} />,
                },
                { id: 'resources', label: 'Resources', content: <ResourcesTab deployment={data} node={nodeData} tick={tick} /> },
                {
                  id: 'deploy',
                  label: 'Deploy',
                  content: (
                    <Container header={<Header variant="h2">Deploy a new release</Header>}>
                      <DeploymentForm
                        key={data.deploymentId}
                        initial={valuesOf(data)}
                        fixedNames
                        submitText={`Deploy v${data.releaseNumber + 1}`}
                        description={`The new release runs as a new deployment; v${data.releaseNumber} keeps running until you stop it. If both use the same host port, stop v${data.releaseNumber} first or choose another port.`}
                        onCreated={(created) => navigate(`/deployments/${created.deploymentId}`)}
                      />
                    </Container>
                  ),
                },
                { id: 'metrics', label: 'Metrics', content: <MetricsTab deployment={data} node={nodeData} tick={tick} /> },
                { id: 'activity', label: 'Activity', content: <ActivityTab entries={entries} loading={activity.loading} /> },
                { id: 'access', label: 'Access', content: <ProjectTokens project={data.project} /> },
                { id: 'settings', label: 'Settings', content: <SettingsTab deployment={data} onChanged={refresh} /> },
              ]}
            />
          )}
        </SpaceBetween>
      </ContentLayout>
    </Shell>
  );
}
