import Alert from '@cloudscape-design/components/alert';
import Box from '@cloudscape-design/components/box';
import Button from '@cloudscape-design/components/button';
import FormField from '@cloudscape-design/components/form-field';
import Header from '@cloudscape-design/components/header';
import Input from '@cloudscape-design/components/input';
import Modal from '@cloudscape-design/components/modal';
import SpaceBetween from '@cloudscape-design/components/space-between';
import Table from '@cloudscape-design/components/table';
import { useRef, useState } from 'react';

import type { ManagedDatabase, ManagedDatabasePage } from '../api/types';
import { newIdempotencyKey, useApiAction } from '../api/useApiAction';
import { useApiGet } from '../api/useApiGet';
import { bytes, dateTime } from '../format';
import { useCursorPages } from '../useCursorPages';
import { CursorPagination } from './CursorPagination';
import { DatabaseStatus } from './DatabaseStatus';

const MIB = 1024 * 1024;
export const MIN_STORAGE_MIB = 32;
export const MAX_STORAGE_MIB = 10240;
const NAME = /^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$/;

export function databasesPath(project: string, after: string | null): string {
  const query = new URLSearchParams({ limit: '50' });
  if (after) query.set('after', after);
  return `/api/v1/projects/${encodeURIComponent(project)}/databases?${query.toString()}`;
}

/** The rules of a new database: a name and whole MiB from 32 MiB to 10 GiB. */
export function databaseErrors(name: string, storageMib: string): { name?: string; storage?: string } {
  const errors: { name?: string; storage?: string } = {};
  if (!NAME.test(name)) {
    errors.name = '1 to 63 lowercase letters, digits or inner hyphens.';
  }
  const mib = /^\d+$/.test(storageMib.trim()) ? Number(storageMib) : NaN;
  if (!(mib >= MIN_STORAGE_MIB && mib <= MAX_STORAGE_MIB)) {
    errors.storage = `Whole MiB from ${MIN_STORAGE_MIB} to ${MAX_STORAGE_MIB}.`;
  }
  return errors;
}

function CreateDatabase({ project, onClose, onCreated }: { project: string; onClose: () => void; onCreated: () => void }) {
  const [name, setName] = useState('');
  const [storage, setStorage] = useState('64');
  const [shown, setShown] = useState(false);
  const action = useApiAction<ManagedDatabase>();
  const key = useRef<{ content: string; key: string } | null>(null);
  const errors = databaseErrors(name, storage);

  async function create() {
    setShown(true);
    if (errors.name || errors.storage) return;
    const body = { name, storageBytes: Number(storage) * MIB };
    const content = JSON.stringify(body);
    if (key.current?.content !== content) key.current = { content, key: newIdempotencyKey() };
    const created = await action.run('POST', `/api/v1/projects/${encodeURIComponent(project)}/databases`, {
      body,
      idempotencyKey: key.current.key,
    });
    if (created) onCreated();
  }

  return (
    <Modal
      visible
      onDismiss={onClose}
      header={`Create a database in ${project}`}
      footer={
        <Box float="right">
          <SpaceBetween direction="horizontal" size="xs">
            <Button variant="link" onClick={onClose}>
              Cancel
            </Button>
            <Button variant="primary" loading={action.busy} onClick={() => void create()}>
              Create
            </Button>
          </SpaceBetween>
        </Box>
      }
    >
      <SpaceBetween size="m">
        {action.error && (
          <Alert type="error">
            {action.error.message} ({action.error.code})
          </Alert>
        )}
        <FormField label="Name" errorText={shown ? errors.name : undefined}>
          <Input value={name} onChange={({ detail }) => setName(detail.value)} placeholder="orders" />
        </FormField>
        <FormField
          label="Storage (MiB)"
          description="Reserved in the storage pool; not a disk quota"
          errorText={shown ? errors.storage : undefined}
        >
          <Input value={storage} onChange={({ detail }) => setStorage(detail.value)} inputMode="numeric" />
        </FormField>
      </SpaceBetween>
    </Modal>
  );
}

function DeleteDatabase({ database, onClose, onDeleted }: { database: ManagedDatabase; onClose: () => void; onDeleted: () => void }) {
  const [typed, setTyped] = useState('');
  const action = useApiAction<ManagedDatabase>();

  async function remove() {
    const result = await action.run(
      'DELETE',
      `/api/v1/projects/${encodeURIComponent(database.project)}/databases/${database.databaseId}`,
      { body: { name: typed } },
    );
    if (result) onDeleted();
  }

  return (
    <Modal
      visible
      onDismiss={onClose}
      header={`Delete ${database.name}?`}
      footer={
        <Box float="right">
          <SpaceBetween direction="horizontal" size="xs">
            <Button variant="link" onClick={onClose}>
              Cancel
            </Button>
            <Button variant="primary" loading={action.busy} disabled={typed !== database.name} onClick={() => void remove()}>
              Delete
            </Button>
          </SpaceBetween>
        </Box>
      }
    >
      <SpaceBetween size="m">
        <Box>The database, its login and its data are removed. This cannot be undone.</Box>
        {action.error && (
          <Alert type="error">
            {action.error.message} ({action.error.code})
          </Alert>
        )}
        <FormField label={`Type ${database.name} to confirm`}>
          <Input value={typed} onChange={({ detail }) => setTyped(detail.value)} />
        </FormField>
      </SpaceBetween>
    </Modal>
  );
}

/**
 * The managed databases of one project. Credentials are not shown
 * here: they are issued with the command-line client.
 */
export function ProjectDatabases({
  project,
  variant = 'container',
  refresh = 0,
}: {
  project: string;
  variant?: 'container' | 'full-page';
  refresh?: number;
}) {
  const pages = useCursorPages();
  const [generation, setGeneration] = useState(0);
  const page = useApiGet<ManagedDatabasePage>(databasesPath(project, pages.cursor), refresh + generation);
  const [creating, setCreating] = useState(false);
  const [deleting, setDeleting] = useState<ManagedDatabase | null>(null);
  const items = (page.data?.databases ?? []).filter((database) => database.status !== 'DELETED');

  function changed() {
    setCreating(false);
    setDeleting(null);
    setGeneration((value) => value + 1);
  }

  return (
    <>
      {page.error && (
        <Box padding={{ bottom: 's' }}>
          <Alert type="error" header="The databases could not be read">
            {page.error.message}
          </Alert>
        </Box>
      )}
      <Table<ManagedDatabase>
        variant={variant}
        header={
          <Header
            variant={variant === 'full-page' ? 'awsui-h1-sticky' : 'h2'}
            counter={page.data ? `(${items.length})` : undefined}
            description={`Managed PostgreSQL databases of ${project}`}
            actions={<Button onClick={() => setCreating(true)}>Create database</Button>}
          >
            Databases
          </Header>
        }
        items={items}
        loading={page.loading && !page.data}
        loadingText="Loading databases"
        trackBy="databaseId"
        pagination={<CursorPagination pages={pages} next={page.data?.nextAfter ?? null} />}
        columnDefinitions={[
          { id: 'name', header: 'Name', cell: (database) => database.name, isRowHeader: true },
          { id: 'status', header: 'Status', cell: (database) => <DatabaseStatus status={database.status} /> },
          { id: 'storage', header: 'Storage', cell: (database) => bytes(database.storageBytes) },
          { id: 'error', header: 'Error', cell: (database) => database.errorCode ?? '-' },
          { id: 'ready', header: 'Ready since', cell: (database) => dateTime(database.readyAt) },
          {
            id: 'actions',
            header: 'Actions',
            cell: (database) => (
              <Button
                variant="inline-link"
                ariaLabel={`Delete ${database.name}`}
                disabled={database.status === 'DELETING'}
                onClick={() => setDeleting(database)}
              >
                Delete
              </Button>
            ),
          },
        ]}
        empty={
          <Box textAlign="center" color="inherit">
            No databases in {project}
          </Box>
        }
      />
      {creating && <CreateDatabase project={project} onClose={() => setCreating(false)} onCreated={changed} />}
      {deleting && <DeleteDatabase database={deleting} onClose={() => setDeleting(null)} onDeleted={changed} />}
    </>
  );
}
