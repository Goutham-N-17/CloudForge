import Alert from '@cloudscape-design/components/alert';
import Box from '@cloudscape-design/components/box';
import Header from '@cloudscape-design/components/header';
import Table from '@cloudscape-design/components/table';

import type { ProjectPage, ProjectSummary } from '../api/types';
import { useApiGet } from '../api/useApiGet';
import { RouterLink } from '../components/RouterLink';
import { dateTime } from '../format';
import { Shell } from '../layout/Shell';
import { useCursorPages } from '../useCursorPages';
import { CursorPagination } from '../components/CursorPagination';

export function projectsPath(after: string | null): string {
  return `/api/v1/projects?limit=100${after ? `&after=${encodeURIComponent(after)}` : ''}`;
}

/** Projects by name with what each holds. */
export function Projects() {
  const pages = useCursorPages();
  const projects = useApiGet<ProjectPage>(projectsPath(pages.cursor));

  return (
    <Shell breadcrumbs={[{ text: 'Projects', href: '/projects' }]}>
      {projects.error && (
        <Box padding={{ bottom: 'l' }}>
          <Alert type="error" header="The projects could not be read">
            {projects.error.message}
          </Alert>
        </Box>
      )}
      <Table<ProjectSummary>
        variant="full-page"
        header={
          <Header variant="awsui-h1-sticky" description="A project groups applications, databases and tokens">
            Projects
          </Header>
        }
        items={projects.data?.projects ?? []}
        loading={projects.loading && !projects.data}
        loadingText="Loading projects"
        trackBy="name"
        pagination={<CursorPagination pages={pages} next={projects.data?.nextAfter ?? null} />}
        columnDefinitions={[
          { id: 'name', header: 'Name', cell: (project) => project.name, isRowHeader: true },
          { id: 'applications', header: 'Applications', cell: (project) => project.applications },
          {
            id: 'deployments',
            header: 'Deployments running',
            cell: (project) => (
              <RouterLink href={`/deployments?project=${encodeURIComponent(project.name)}`}>
                {`${project.runningDeployments} of ${project.deployments}`}
              </RouterLink>
            ),
          },
          {
            id: 'databases',
            header: 'Databases',
            cell: (project) => (
              <RouterLink href={`/databases?project=${encodeURIComponent(project.name)}`}>
                {String(project.managedDatabases)}
              </RouterLink>
            ),
          },
          {
            id: 'access',
            header: 'Access',
            cell: (project) => (
              <RouterLink href={`/projects/${encodeURIComponent(project.name)}/access`}>Tokens</RouterLink>
            ),
          },
          { id: 'created', header: 'Created', cell: (project) => dateTime(project.createdAt) },
        ]}
        empty={<Box textAlign="center">No projects yet</Box>}
      />
    </Shell>
  );
}
