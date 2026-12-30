import { screen, waitFor, within } from '@testing-library/react';
import { describe, expect, it } from 'vitest';

import { databaseErrors } from '../components/ProjectDatabases';
import { lifetimeError } from '../components/ProjectTokens';
import { bytes } from '../format';
import { fakeControlPlane, json } from '../test/fakeApi';
import { DATABASE_ID, DEPLOYMENT_ID, ISSUED_TOKEN, overview, TOKEN_ID } from '../test/fixtures';
import { renderSignedIn } from '../test/renderApp';

describe('projects', () => {
  it('lists the projects with what they hold and links to them', async () => {
    fakeControlPlane();

    await renderSignedIn('/projects');

    const table = await screen.findByRole('table');
    const shop = (await within(table).findByText('shop')).closest('tr')!;
    expect(within(shop).getByRole('link', { name: '3 of 4' })).toHaveAttribute('href', '/deployments?project=shop');
    expect(within(shop).getByRole('link', { name: '1' })).toHaveAttribute('href', '/databases?project=shop');
    expect(within(shop).getByRole('link', { name: 'Tokens' })).toHaveAttribute('href', '/projects/shop/access');
  });
});

describe('databases', () => {
  it('shows the storage pool and the databases of the first project, without deleted ones', async () => {
    const { calls } = fakeControlPlane();

    await renderSignedIn('/databases');

    expect(await screen.findByText('10 GiB of 100 GiB')).toBeInTheDocument();
    const table = await screen.findByRole('table', { name: /Databases/ });
    await within(table).findByText('orders');
    expect(within(table).getByText('64 MiB')).toBeInTheDocument();
    expect(within(table).getByText('PROVISIONING_FAILED')).toBeInTheDocument();
    expect(within(table).queryByText('old')).not.toBeInTheDocument();
    expect(calls.map((call) => call.path)).toContain('/api/v1/projects/blog/databases?limit=50');
  });

  it('reads the databases of the project in the address', async () => {
    const { calls } = fakeControlPlane();

    await renderSignedIn('/databases?project=shop');

    await screen.findByText('orders');
    expect(calls.map((call) => call.path)).toContain('/api/v1/projects/shop/databases?limit=50');
  });

  it('creates a database with an idempotency key and whole MiB', async () => {
    const { calls } = fakeControlPlane();
    const { user } = await renderSignedIn('/databases?project=shop');

    await user.click(await screen.findByRole('button', { name: 'Create database' }));
    const dialog = await screen.findByRole('dialog');
    await user.type(within(dialog).getByLabelText('Name'), 'carts');
    await user.clear(within(dialog).getByLabelText(/^Storage/));
    await user.type(within(dialog).getByLabelText(/^Storage/), '128');
    await user.click(within(dialog).getByRole('button', { name: 'Create' }));

    await waitFor(() => expect(calls.some((call) => call.method === 'POST')).toBe(true));
    const post = calls.find((call) => call.method === 'POST');
    expect(post?.path).toBe('/api/v1/projects/shop/databases');
    expect(post?.body).toEqual({ name: 'carts', storageBytes: 134217728 });
    expect(post?.idempotencyKey).toMatch(/^[0-9a-f-]{36}$/);
  });

  it('deletes a database only after its name is typed', async () => {
    const { calls } = fakeControlPlane();
    const { user } = await renderSignedIn('/databases?project=shop');

    await user.click(await screen.findByRole('button', { name: 'Delete orders' }));
    const dialog = await screen.findByRole('dialog');
    const confirm = within(dialog).getByRole('button', { name: 'Delete' });
    expect(confirm).toBeDisabled();
    await user.type(within(dialog).getByLabelText('Type orders to confirm'), 'orders');
    await user.click(confirm);

    await waitFor(() => expect(calls.some((call) => call.method === 'DELETE')).toBe(true));
    const deletion = calls.find((call) => call.method === 'DELETE');
    expect(deletion?.path).toBe(`/api/v1/projects/shop/databases/${DATABASE_ID}`);
    expect(deletion?.body).toEqual({ name: 'orders' });
  });

  it('checks the name and storage of a new database', () => {
    expect(databaseErrors('orders', '64')).toEqual({});
    expect(databaseErrors('Orders', '31')).toEqual({
      name: '1 to 63 lowercase letters, digits or inner hyphens.',
      storage: 'Whole MiB from 32 to 10240.',
    });
    expect(databaseErrors('orders', '10241').storage).toBeDefined();
    expect(databaseErrors('orders', '64.5').storage).toBeDefined();
    expect(bytes(10737418240)).toBe('10 GiB');
    expect(bytes(7930403)).toBe('7.6 MiB');
  });
});

describe('project tokens', () => {
  it('issues a token, shows it once and keeps it nowhere', async () => {
    const { calls } = fakeControlPlane();
    const { user } = await renderSignedIn('/projects/shop/access');

    await screen.findByText(TOKEN_ID);
    await user.click(screen.getByRole('button', { name: 'Issue token' }));
    await user.click(within(await screen.findByRole('dialog', { name: /Issue a token/ })).getByRole('button', { name: 'Issue' }));

    const shown = await screen.findByRole('dialog', { name: 'Token issued' });
    expect(within(shown).getByText(ISSUED_TOKEN)).toBeInTheDocument();
    expect(calls.find((call) => call.method === 'POST')?.body).toEqual({ lifetimeDays: 30 });
    await user.click(within(shown).getByRole('button', { name: 'Done' }));

    await waitFor(() => expect(document.body.innerHTML).not.toContain(ISSUED_TOKEN));
    expect(window.localStorage.length + window.sessionStorage.length).toBe(0);
  });

  it('revokes a token after confirmation', async () => {
    const { calls } = fakeControlPlane();
    const { user } = await renderSignedIn('/projects/shop/access');

    await user.click(await screen.findByRole('button', { name: `Revoke ${TOKEN_ID}` }));
    await user.click(within(await screen.findByRole('dialog', { name: 'Revoke this token?' })).getByRole('button', { name: 'Revoke' }));

    await waitFor(() => expect(calls.some((call) => call.method === 'DELETE')).toBe(true));
    expect(calls.find((call) => call.method === 'DELETE')?.path).toBe(`/api/v1/projects/shop/tokens/${TOKEN_ID}`);
  });

  it('checks the lifetime of a token', () => {
    expect(lifetimeError('1')).toBeUndefined();
    expect(lifetimeError('365')).toBeUndefined();
    expect(lifetimeError('0')).toBeDefined();
    expect(lifetimeError('366')).toBeDefined();
    expect(lifetimeError('7.5')).toBeDefined();
  });

  it('is a tab of the application page, with the databases under Resources', async () => {
    fakeControlPlane();
    const { user } = await renderSignedIn(`/deployments/${DEPLOYMENT_ID}?tab=resources`);

    expect(await screen.findByText('orders')).toBeInTheDocument();
    await user.click(screen.getByRole('tab', { name: 'Access' }));
    expect(await screen.findByText(TOKEN_ID)).toBeInTheDocument();
  });
});

describe('audit', () => {
  it('lists the audit events with outcome and reason', async () => {
    const { calls } = fakeControlPlane();

    await renderSignedIn('/audit');

    const table = await screen.findByRole('table');
    const denied = (await within(table).findByText('Database delete')).closest('tr')!;
    expect(denied).toHaveTextContent('Denied');
    expect(denied).toHaveTextContent('CONFIRMATION_MISMATCH');
    expect(denied).toHaveTextContent('Project');
    expect(within(table).getByText('Project token issue').closest('tr')).toHaveTextContent('Succeeded');
    expect(calls.map((call) => call.path)).toContain('/api/v1/audit/events?limit=50');
  });

  it('reads the events of one project', async () => {
    const { calls } = fakeControlPlane();
    const { user } = await renderSignedIn('/audit');

    await screen.findByText('Database delete');
    await user.click(screen.getByRole('button', { name: /Project/ }));
    await user.click(await screen.findByRole('option', { name: 'shop' }));

    await waitFor(() => expect(calls.map((call) => call.path)).toContain('/api/v1/audit/events?limit=50&project=shop'));
  });
});

describe('navigation', () => {
  it('reaches every page from the side navigation', async () => {
    fakeControlPlane();
    await renderSignedIn('/');

    const navigation = screen.getByRole('navigation', { name: 'Side navigation' });
    expect(within(navigation).getAllByRole('link').map((link) => link.textContent)).toEqual([
      'Platform',
      'Dashboard',
      'Projects',
      'Deployments',
      'Nodes',
      'Databases',
      'Audit',
    ]);
  });

  it('links a failed database alert to the databases of its project', async () => {
    fakeControlPlane((call) =>
      call.path === '/api/v1/overview?days=14'
        ? json(200, overview({
            alerts: [{ severity: 'ERROR', kind: 'DATABASE_FAILED', subjectId: DATABASE_ID, subject: 'shop/events', since: '2026-12-29T09:30:00Z' }],
            alertsTotal: 1,
          }))
        : undefined,
    );
    await renderSignedIn('/');

    const alerts = await screen.findByRole('table', { name: /^Alerts/ });
    expect(await within(alerts).findByRole('link', { name: 'shop/events' })).toHaveAttribute('href', '/databases?project=shop');
  });
});
