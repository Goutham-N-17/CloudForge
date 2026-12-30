import Alert from '@cloudscape-design/components/alert';
import Box from '@cloudscape-design/components/box';
import Button from '@cloudscape-design/components/button';
import Header from '@cloudscape-design/components/header';
import Pagination from '@cloudscape-design/components/pagination';
import Select, { type SelectProps } from '@cloudscape-design/components/select';
import SpaceBetween from '@cloudscape-design/components/space-between';
import Table from '@cloudscape-design/components/table';
import { useState } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';

import type { Deployment, DeploymentPage, ProjectPage } from '../api/types';
import { useApiGet } from '../api/useApiGet';
import { DeploymentStatus } from '../components/DeploymentStatus';
import { RouterLink } from '../components/RouterLink';
import { dateTime } from '../format';
import { Shell } from '../layout/Shell';
import { useRefresh } from '../useRefresh';

export const DEPLOYMENT_PAGE_SIZE = 25;

export function deploymentsPath(project: string, before: string | null): string {
  const query = new URLSearchParams({ limit: String(DEPLOYMENT_PAGE_SIZE) });
  if (project) query.set('project', project);
  if (before) query.set('before', before);
  return `/api/v1/deployments?${query.toString()}`;
}

const ALL: SelectProps.Option = { value: '', label: 'All projects' };

/** Deployments newest first, a page at a time, for one project or all. */
export function Deployments() {
  const navigate = useNavigate();
  const [params, setParams] = useSearchParams();
  const project = params.get('project') ?? '';
  // The keys of the pages seen so far; the Control Plane pages by key.
  const [cursors, setCursors] = useState<(string | null)[]>([null]);
  const [index, setIndex] = useState(0);
  const { tick, refresh } = useRefresh();
  const page = useApiGet<DeploymentPage>(deploymentsPath(project, cursors[index] ?? null), tick);
  const projects = useApiGet<ProjectPage>('/api/v1/projects?limit=200');

  const options: SelectProps.Option[] = [
    ALL,
    ...(projects.data?.projects ?? []).map((item) => ({ value: item.name, label: item.name })),
  ];
  const next = page.data?.nextBefore ?? null;

  function choose(nextProject: string) {
    setCursors([null]);
    setIndex(0);
    setParams(nextProject ? { project: nextProject } : {});
  }

  function turn(pageIndex: number) {
    if (pageIndex === cursors.length && next) {
      setCursors([...cursors, next]);
    }
    setIndex(Math.min(pageIndex, cursors.length));
  }

  return (
    <Shell breadcrumbs={[{ text: 'Deployments', href: '/deployments' }]}>
      {page.error && (
        <Box padding={{ bottom: 'l' }}>
          <Alert type="error" header="The deployments could not be read">
            {page.error.message}
          </Alert>
        </Box>
      )}
      <Table<Deployment>
        variant="full-page"
        header={
          <Header
            variant="awsui-h1-sticky"
            description="Every deployment, newest first; each runs one release of an application"
            actions={
              <SpaceBetween direction="horizontal" size="xs">
                <Button iconName="refresh" ariaLabel="Refresh deployments" onClick={refresh} loading={page.loading} />
                <Button variant="primary" onClick={() => navigate('/deployments/new')}>
                  Create deployment
                </Button>
              </SpaceBetween>
            }
          >
            Deployments
          </Header>
        }
        filter={
          <Select
            selectedOption={options.find((option) => option.value === project) ?? { value: project, label: project }}
            options={options}
            onChange={({ detail }) => choose(detail.selectedOption.value ?? '')}
            ariaLabel="Project"
            inlineLabelText="Project"
            statusType={projects.loading ? 'loading' : projects.error ? 'error' : 'finished'}
            loadingText="Loading projects"
            errorText="The projects could not be read"
          />
        }
        pagination={
          <Pagination
            currentPageIndex={index + 1}
            pagesCount={cursors.length}
            openEnd={next !== null}
            onChange={({ detail }) => turn(detail.currentPageIndex - 1)}
            onNextPageClick={({ detail }) => {
              if (!detail.requestedPageAvailable) turn(index + 1);
            }}
            ariaLabels={{
              nextPageLabel: 'Next page',
              previousPageLabel: 'Previous page',
              pageLabel: (number) => `Page ${number}`,
            }}
          />
        }
        items={page.data?.deployments ?? []}
        loading={page.loading && !page.data}
        loadingText="Loading deployments"
        trackBy="deploymentId"
        columnDefinitions={[
          {
            id: 'application',
            header: 'Application',
            cell: (item) => (
              <RouterLink href={`/deployments/${item.deploymentId}`}>{item.application}</RouterLink>
            ),
            isRowHeader: true,
          },
          { id: 'project', header: 'Project', cell: (item) => item.project },
          { id: 'status', header: 'Status', cell: (item) => <DeploymentStatus deployment={item} /> },
          { id: 'release', header: 'Release', cell: (item) => `v${item.releaseNumber}` },
          { id: 'image', header: 'Image', cell: (item) => item.image },
          {
            id: 'port',
            header: 'Port',
            cell: (item) => (item.hostPort ? `${item.hostPort} → ${item.containerPort}` : '-'),
          },
          { id: 'created', header: 'Created', cell: (item) => dateTime(item.createdAt) },
        ]}
        empty={
          <Box textAlign="center" color="inherit">
            <SpaceBetween size="xs">
              <b>No deployments</b>
              <Box variant="p" color="inherit">
                {project ? 'This project has no deployment.' : 'Nothing has been deployed yet.'}
              </Box>
              <Button onClick={() => navigate('/deployments/new')}>Create deployment</Button>
            </SpaceBetween>
          </Box>
        }
      />
    </Shell>
  );
}
