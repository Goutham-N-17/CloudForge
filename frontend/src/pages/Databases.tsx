import Alert from '@cloudscape-design/components/alert';
import Box from '@cloudscape-design/components/box';
import ColumnLayout from '@cloudscape-design/components/column-layout';
import Container from '@cloudscape-design/components/container';
import ContentLayout from '@cloudscape-design/components/content-layout';
import Header from '@cloudscape-design/components/header';
import ProgressBar from '@cloudscape-design/components/progress-bar';
import Select from '@cloudscape-design/components/select';
import SpaceBetween from '@cloudscape-design/components/space-between';
import { useSearchParams } from 'react-router-dom';

import type { ProjectPage, StoragePool } from '../api/types';
import { useApiGet } from '../api/useApiGet';
import { ProjectDatabases } from '../components/ProjectDatabases';
import { bytes, percentOf } from '../format';
import { Shell } from '../layout/Shell';
import { useRefresh } from '../useRefresh';

function Pool({ pool }: { pool: StoragePool | null }) {
  return (
    <Container
      header={
        <Header variant="h2" description="Space reserved by databases against the space of the pool">
          Storage pool
        </Header>
      }
    >
      <ColumnLayout columns={2}>
        <ProgressBar
          label="Reserved"
          value={pool ? percentOf(pool.reservedBytes, pool.capacityBytes) : 0}
          additionalInfo={pool ? `${bytes(pool.reservedBytes)} of ${bytes(pool.capacityBytes)}` : '-'}
        />
        <ProgressBar
          label="Used"
          value={pool ? percentOf(pool.usedBytes, pool.capacityBytes) : 0}
          additionalInfo={
            pool ? `${bytes(pool.usedBytes)} measured in ${pool.allocations} databases` : '-'
          }
        />
      </ColumnLayout>
      {pool && pool.overReservation.length > 0 && (
        <Box padding={{ top: 's' }}>
          <Alert type="warning">
            Using more than reserved: {pool.overReservation.map((over) => `${over.project}/${over.name}`).join(', ')}
          </Alert>
        </Box>
      )}
    </Container>
  );
}

/** The storage pool and the managed databases of one project. */
export function Databases() {
  const [params, setParams] = useSearchParams();
  const { tick } = useRefresh();
  const projects = useApiGet<ProjectPage>('/api/v1/projects?limit=200');
  const pool = useApiGet<StoragePool>('/api/v1/provisioning/storage', tick);
  const names = (projects.data?.projects ?? []).map((project) => project.name);
  const project = params.get('project') ?? names[0] ?? '';

  return (
    <Shell breadcrumbs={[{ text: 'Databases', href: '/databases' }]}>
      <ContentLayout header={<Header variant="h1">Databases</Header>}>
        <SpaceBetween size="l">
          {pool.error && (
            <Alert type="error" header="The storage pool could not be read">
              {pool.error.message}
            </Alert>
          )}
          <Pool pool={pool.data} />
          <Select
            selectedOption={project ? { value: project, label: project } : null}
            options={names.map((name) => ({ value: name, label: name }))}
            onChange={({ detail }) => setParams({ project: detail.selectedOption.value ?? '' })}
            ariaLabel="Project"
            inlineLabelText="Project"
            placeholder="Choose a project"
            statusType={projects.loading ? 'loading' : 'finished'}
            loadingText="Loading projects"
            empty="No projects yet"
          />
          {project ? (
            <ProjectDatabases key={project} project={project} refresh={tick} />
          ) : (
            !projects.loading && <Box color="text-body-secondary">No projects yet; a project is created with its first deployment or token.</Box>
          )}
        </SpaceBetween>
      </ContentLayout>
    </Shell>
  );
}
