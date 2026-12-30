import Alert from '@cloudscape-design/components/alert';
import Box from '@cloudscape-design/components/box';
import Button from '@cloudscape-design/components/button';
import Header from '@cloudscape-design/components/header';
import Pagination from '@cloudscape-design/components/pagination';
import Select, { type SelectProps } from '@cloudscape-design/components/select';
import SpaceBetween from '@cloudscape-design/components/space-between';
import Table from '@cloudscape-design/components/table';
import { useSearchParams } from 'react-router-dom';

import type { NodePage, NodeResponse, NodeStatus as Status } from '../api/types';
import { useApiGet } from '../api/useApiGet';
import { NODE_STATUSES, NodeStatus } from '../components/NodeStatus';
import { RouterLink } from '../components/RouterLink';
import { dateTime, mebibytes, percentOf, words } from '../format';
import { Shell } from '../layout/Shell';
import { useRefresh } from '../useRefresh';

export const NODE_PAGE_SIZE = 20;

const ALL: SelectProps.Option = { value: '', label: 'Any status but removed' };
const STATUS_OPTIONS: SelectProps.Option[] = [
  ALL,
  ...NODE_STATUSES.map((status) => ({ value: status, label: words(status) })),
];

export function nodesPath(page: number, status: string): string {
  const query = new URLSearchParams({ page: String(page), size: String(NODE_PAGE_SIZE) });
  if (status) {
    query.set('status', status);
  }
  return `/api/v1/nodes?${query.toString()}`;
}

function memory(node: NodeResponse): string {
  if (node.memoryUsedMib === null) {
    return `- of ${mebibytes(node.memoryCapacityMib)}`;
  }
  return `${mebibytes(node.memoryUsedMib)} of ${mebibytes(node.memoryCapacityMib)} (${percentOf(node.memoryUsedMib, node.memoryCapacityMib)}%)`;
}

/** The nodes of the platform, a page at a time, with a status filter. */
export function Nodes() {
  const [params, setParams] = useSearchParams();
  const page = Math.max(0, Number(params.get('page') ?? '0') || 0);
  const status = NODE_STATUSES.includes(params.get('status') as Status) ? (params.get('status') ?? '') : '';
  const { tick, refresh } = useRefresh();
  const nodes = useApiGet<NodePage>(nodesPath(page, status), tick);

  function show(next: { page?: number; status?: string }) {
    const query = new URLSearchParams();
    const nextStatus = next.status ?? status;
    const nextPage = next.page ?? page;
    if (nextStatus) query.set('status', nextStatus);
    if (nextPage > 0) query.set('page', String(nextPage));
    setParams(query);
  }

  const data = nodes.data;

  return (
    <Shell breadcrumbs={[{ text: 'Nodes', href: '/nodes' }]}>
      {nodes.error && (
        <Box padding={{ bottom: 'l' }}>
          <Alert type="error" header="The nodes could not be read">
            {nodes.error.message}
          </Alert>
        </Box>
      )}
      <Table<NodeResponse>
        variant="full-page"
        header={
          <Header
            variant="awsui-h1-sticky"
            counter={data ? `(${data.totalElements})` : undefined}
            description="Hosts that run an Agent and the workloads placed on them"
            actions={<Button iconName="refresh" ariaLabel="Refresh nodes" onClick={refresh} loading={nodes.loading} />}
          >
            Nodes
          </Header>
        }
        filter={
          <Select
            selectedOption={STATUS_OPTIONS.find((option) => option.value === status) ?? ALL}
            options={STATUS_OPTIONS}
            onChange={({ detail }) => show({ status: detail.selectedOption.value ?? '', page: 0 })}
            ariaLabel="Status"
            inlineLabelText="Status"
          />
        }
        pagination={
          <Pagination
            currentPageIndex={page + 1}
            pagesCount={Math.max(1, data?.totalPages ?? 1)}
            onChange={({ detail }) => show({ page: detail.currentPageIndex - 1 })}
            ariaLabels={{
              nextPageLabel: 'Next page',
              previousPageLabel: 'Previous page',
              pageLabel: (number) => `Page ${number}`,
            }}
          />
        }
        items={data?.nodes ?? []}
        loading={nodes.loading && !data}
        loadingText="Loading nodes"
        trackBy="nodeId"
        columnDefinitions={[
          {
            id: 'name',
            header: 'Name',
            cell: (node) => <RouterLink href={`/nodes/${node.nodeId}`}>{node.nodeName}</RouterLink>,
            isRowHeader: true,
          },
          { id: 'status', header: 'Status', cell: (node) => <NodeStatus status={node.status} /> },
          {
            id: 'cpu',
            header: 'CPU use',
            cell: (node) => (node.cpuUsagePercent === null ? '-' : `${node.cpuUsagePercent.toFixed(1)}%`),
          },
          { id: 'memory', header: 'Memory used', cell: memory },
          { id: 'workloads', header: 'Workloads', cell: (node) => node.runningWorkloads ?? '-' },
          { id: 'schedulable', header: 'Takes deployments', cell: (node) => (node.schedulable ? 'Yes' : 'No') },
          { id: 'heartbeat', header: 'Last heartbeat', cell: (node) => dateTime(node.lastHeartbeatAt) },
        ]}
        empty={
          <Box textAlign="center" color="inherit">
            <SpaceBetween size="xxs">
              <b>No nodes</b>
              <Box variant="p" color="inherit">
                {status ? 'No node has this status.' : 'No Agent has registered yet.'}
              </Box>
            </SpaceBetween>
          </Box>
        }
      />
    </Shell>
  );
}
