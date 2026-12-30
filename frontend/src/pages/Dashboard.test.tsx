import { screen, waitFor, within } from '@testing-library/react';
import { describe, expect, it } from 'vitest';

import { fakeControlPlane, json, refused } from '../test/fakeApi';
import { NODE_A, NODE_B, overview } from '../test/fixtures';
import { renderSignedIn } from '../test/renderApp';

describe('dashboard', () => {
  it('reads the overview of 14 days and the metrics of each node for the last hour', async () => {
    const { calls } = fakeControlPlane();

    await renderSignedIn();

    await waitFor(() => {
      const paths = calls.map((call) => call.path);
      expect(paths).toContain('/api/v1/overview?days=14');
      expect(paths).toContain(`/api/v1/nodes/${NODE_A}/metrics?minutes=60&limit=2000`);
      expect(paths).toContain(`/api/v1/nodes/${NODE_B}/metrics?minutes=60&limit=2000`);
    });
  });

  it('shows the counters of the platform', async () => {
    fakeControlPlane();

    await renderSignedIn();

    await waitFor(() => expect(screen.getByText('Nodes ready').nextElementSibling).toHaveTextContent('1 / 2'));
    expect(screen.getByText('Deployments running').nextElementSibling).toHaveTextContent('3 / 5');
    // 'Projects' is also a link of the side navigation; the counter is the label with a value.
    expect(screen.getAllByText('Projects').map((label) => label.nextElementSibling?.textContent)).toContain('2');
    expect(screen.getByText('Managed databases ready').nextElementSibling).toHaveTextContent('1 / 1');
  });

  it('shows what needs attention in the service health', async () => {
    fakeControlPlane();

    await renderSignedIn();

    expect(await screen.findByText('1 nodes')).toBeInTheDocument();
    expect(screen.getByText('1 deployments')).toBeInTheDocument();
    expect(screen.getByText('2 alerts')).toBeInTheDocument();
  });

  it('lists the alerts with their severity, kind, subject and count', async () => {
    fakeControlPlane();

    await renderSignedIn();

    const table = await screen.findByRole('table', { name: /^Alerts/ });
    const rows = await within(table).findAllByRole('row');
    expect(rows).toHaveLength(3);
    expect(rows[1]).toHaveTextContent('Error');
    expect(rows[1]).toHaveTextContent('Node unreachable');
    expect(rows[1]).toHaveTextContent('node-b');
    expect(rows[2]).toHaveTextContent('Warning');
    expect(rows[2]).toHaveTextContent('Deployment not running');
    expect(rows[2]).toHaveTextContent('shop/web');
    expect(screen.getByRole('heading', { name: /Alerts/, level: 2 })).toHaveTextContent('(2)');
  });

  it('says how many alerts are not shown when the overview caps them', async () => {
    fakeControlPlane((call) =>
      call.path.startsWith('/api/v1/overview') ? json(200, overview({ alertsTotal: 75 })) : undefined,
    );

    await renderSignedIn();

    expect(await screen.findByText('The 2 most severe and newest of 75')).toBeInTheDocument();
  });

  it('shows the reservations of each node against its capacity', async () => {
    fakeControlPlane();

    await renderSignedIn();

    const table = await screen.findByRole('table', { name: /^Capacity/ });
    await within(table).findByText('node-a');
    expect(within(table).getByText('1.5 cores of 4 cores')).toBeInTheDocument();
    expect(within(table).getByText('2 GiB of 8 GiB')).toBeInTheDocument();
    expect(within(table).getByText('Unreachable')).toBeInTheDocument();
  });

  it('shows the commands per day as a table on request', async () => {
    fakeControlPlane();
    const { user } = await renderSignedIn();

    await screen.findByRole('heading', { name: 'Commands per day', level: 2 });
    await user.click(screen.getByText('Show commands as a table'));

    const table = await screen.findByRole('table', { name: 'Commands per day' });
    const row = within(table).getByText('2026-12-28').closest('tr')!;
    expect(within(row).getAllByRole('cell').map((cell) => cell.textContent)).toEqual(['2026-12-28', '4', '1', '0', '0']);
    expect(within(table).getAllByRole('row')).toHaveLength(15);
  });

  it('shows the CPU use of each node as a table on request', async () => {
    fakeControlPlane();
    const { user } = await renderSignedIn();

    await screen.findByRole('heading', { name: 'CPU use by node', level: 2 });
    await user.click(screen.getByText('Show CPU use as a table'));

    const table = await screen.findByRole('table', { name: 'CPU use by node' });
    const row = (await within(table).findByText('node-a')).closest('tr')!;
    expect(within(row).getAllByRole('cell').map((cell) => cell.textContent)).toEqual([
      'node-a',
      '30.5%',
      '20.2%',
      '30.5%',
      '3',
    ]);
  });

  it('reads another window when the operator picks one', async () => {
    const { calls } = fakeControlPlane();
    const { user } = await renderSignedIn();

    await screen.findByRole('heading', { name: 'Commands per day', level: 2 });
    await user.click(screen.getByRole('button', { name: '30d' }));
    await user.click(screen.getByRole('button', { name: '6h' }));

    await waitFor(() => {
      const paths = calls.map((call) => call.path);
      expect(paths).toContain('/api/v1/overview?days=30');
      expect(paths).toContain(`/api/v1/nodes/${NODE_A}/metrics?minutes=360&limit=2000`);
    });
  });

  it('reads everything again on refresh', async () => {
    const { calls } = fakeControlPlane();
    const { user } = await renderSignedIn();

    await screen.findByRole('table', { name: /^Alerts/ });
    const before = calls.filter((call) => call.path === '/api/v1/overview?days=14').length;
    await user.click(screen.getByRole('button', { name: 'Refresh' }));

    await waitFor(() =>
      expect(calls.filter((call) => call.path === '/api/v1/overview?days=14').length).toBe(before + 1),
    );
  });

  it('shows empty states without alerts, nodes or commands', async () => {
    fakeControlPlane((call) =>
      call.path.startsWith('/api/v1/overview')
        ? json(200, overview({ alerts: [], alertsTotal: 0, capacity: [], commandsPerDay: [] }))
        : undefined,
    );

    await renderSignedIn();

    expect(await screen.findByText('No alerts')).toBeInTheDocument();
    expect(screen.getByText('No nodes are registered')).toBeInTheDocument();
    expect(screen.getByText('No commands')).toBeInTheDocument();
  });

  it('says when the overview cannot be read', async () => {
    fakeControlPlane((call) =>
      call.path.startsWith('/api/v1/overview') && call.path !== '/api/v1/overview?days=1'
        ? json(500, { status: 500, code: 'INTERNAL_ERROR', message: 'Internal server error' })
        : undefined,
    );

    await renderSignedIn();

    expect(await screen.findByText('The overview could not be read')).toBeInTheDocument();
  });

  it('signs out when a metric read is refused', async () => {
    fakeControlPlane((call) => (call.path.includes('/metrics') ? refused(call.path) : undefined));

    await renderSignedIn().catch(() => undefined);

    expect(
      await screen.findByText(/The Control Plane refused the token, so you were signed out/),
    ).toBeInTheDocument();
  });
});
