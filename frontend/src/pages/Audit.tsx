import Alert from '@cloudscape-design/components/alert';
import Box from '@cloudscape-design/components/box';
import Header from '@cloudscape-design/components/header';
import Select, { type SelectProps } from '@cloudscape-design/components/select';
import StatusIndicator from '@cloudscape-design/components/status-indicator';
import Table from '@cloudscape-design/components/table';
import { useSearchParams } from 'react-router-dom';

import type { AuditEvent, AuditEventPage, ProjectPage } from '../api/types';
import { useApiGet } from '../api/useApiGet';
import { CursorPagination } from '../components/CursorPagination';
import { dateTime, words } from '../format';
import { Shell } from '../layout/Shell';
import { useCursorPages } from '../useCursorPages';

export function auditPath(project: string, before: string | null): string {
  const query = new URLSearchParams({ limit: '50' });
  if (project) query.set('project', project);
  if (before) query.set('before', before);
  return `/api/v1/audit/events?${query.toString()}`;
}

const ALL: SelectProps.Option = { value: '', label: 'All projects' };

/** Changes to tokens and databases, and refused attempts, newest first. */
export function Audit() {
  const [params, setParams] = useSearchParams();
  const project = params.get('project') ?? '';
  const pages = useCursorPages();
  const events = useApiGet<AuditEventPage>(auditPath(project, pages.cursor));
  const projects = useApiGet<ProjectPage>('/api/v1/projects?limit=200');
  const options = [ALL, ...(projects.data?.projects ?? []).map((item) => ({ value: item.name, label: item.name }))];

  return (
    <Shell breadcrumbs={[{ text: 'Audit', href: '/audit' }]}>
      {events.error && (
        <Box padding={{ bottom: 'l' }}>
          <Alert type="error" header="The audit events could not be read">
            {events.error.message}
          </Alert>
        </Box>
      )}
      <Table<AuditEvent>
        variant="full-page"
        header={
          <Header variant="awsui-h1-sticky" description="Tokens and databases changed or refused, newest first">
            Audit
          </Header>
        }
        filter={
          <Select
            selectedOption={options.find((option) => option.value === project) ?? { value: project, label: project }}
            options={options}
            onChange={({ detail }) => {
              pages.reset();
              setParams(detail.selectedOption.value ? { project: detail.selectedOption.value } : {});
            }}
            ariaLabel="Project"
            inlineLabelText="Project"
          />
        }
        pagination={<CursorPagination pages={pages} next={events.data?.nextBefore ?? null} />}
        items={events.data?.events ?? []}
        loading={events.loading && !events.data}
        loadingText="Loading audit events"
        trackBy="id"
        columnDefinitions={[
          { id: 'when', header: 'When', cell: (event) => dateTime(event.occurredAt) },
          { id: 'action', header: 'Action', cell: (event) => words(event.action), isRowHeader: true },
          {
            id: 'outcome',
            header: 'Outcome',
            cell: (event) => (
              <StatusIndicator type={event.outcome === 'SUCCEEDED' ? 'success' : 'error'}>{words(event.outcome)}</StatusIndicator>
            ),
          },
          { id: 'project', header: 'Project', cell: (event) => event.project ?? '-' },
          { id: 'actor', header: 'By', cell: (event) => words(event.actorType) },
          { id: 'reason', header: 'Reason', cell: (event) => event.reason ?? '-' },
          { id: 'request', header: 'Request ID', cell: (event) => event.requestId ?? '-' },
        ]}
        empty={<Box textAlign="center">No audit events</Box>}
      />
    </Shell>
  );
}
