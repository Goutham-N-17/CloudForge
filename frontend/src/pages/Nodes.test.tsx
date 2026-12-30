import { screen, waitFor, within } from '@testing-library/react';
import { describe, expect, it } from 'vitest';

import { sectionOf } from '../layout/Shell';
import { fakeControlPlane, json } from '../test/fakeApi';
import { NODE_A, NODE_B, node, nodePage } from '../test/fixtures';
import { renderSignedIn } from '../test/renderApp';

describe('node list', () => {
  it('lists the nodes with their status, use and heartbeat', async () => {
    const { calls } = fakeControlPlane();

    await renderSignedIn('/nodes');

    const table = await screen.findByRole('table');
    await within(table).findByText('node-a');
    const rows = within(table).getAllByRole('row');
    expect(rows).toHaveLength(3);
    expect(rows[1]).toHaveTextContent('Ready');
    expect(rows[1]).toHaveTextContent('12.5%');
    expect(rows[1]).toHaveTextContent('2 GiB of 8 GiB (25%)');
    expect(rows[1]).toHaveTextContent('Yes');
    expect(rows[2]).toHaveTextContent('Unreachable');
    expect(rows[2]).toHaveTextContent('- of 8 GiB');
    expect(screen.getByRole('heading', { name: /Nodes/, level: 1 })).toHaveTextContent('(2)');
    expect(calls.map((call) => call.path)).toContain('/api/v1/nodes?page=0&size=20');
  });

  it('marks Nodes in the side navigation', async () => {
    fakeControlPlane();

    await renderSignedIn('/nodes');

    const navigation = screen.getByRole('navigation', { name: 'Side navigation' });
    expect(within(navigation).getByRole('link', { name: 'Nodes' })).toHaveAttribute('aria-current', 'page');
    expect(sectionOf('/nodes/abc')).toBe('/nodes');
    expect(sectionOf('/')).toBe('/');
  });

  it('reads the nodes of one status when the operator filters', async () => {
    const { calls } = fakeControlPlane();
    const { user } = await renderSignedIn('/nodes');

    await screen.findByText('node-a');
    await user.click(screen.getByRole('button', { name: /Status/ }));
    await user.click(await screen.findByRole('option', { name: 'Unreachable' }));

    await waitFor(() =>
      expect(calls.map((call) => call.path)).toContain('/api/v1/nodes?page=0&size=20&status=UNREACHABLE'),
    );
  });

  it('reads the next page', async () => {
    const { calls } = fakeControlPlane((call) =>
      call.path.startsWith('/api/v1/nodes?') ? json(200, nodePage([node()], 0, 25)) : undefined,
    );
    const { user } = await renderSignedIn('/nodes');

    await screen.findByText('node-a');
    await user.click(screen.getByRole('button', { name: 'Next page' }));

    await waitFor(() => expect(calls.map((call) => call.path)).toContain('/api/v1/nodes?page=1&size=20'));
  });

  it('opens a node from the list', async () => {
    fakeControlPlane();
    const { user } = await renderSignedIn('/nodes');

    await user.click(await screen.findByRole('link', { name: 'node-b' }));

    expect(await screen.findByRole('heading', { name: 'node-b', level: 1 })).toBeInTheDocument();
  });

  it('says when no node has registered', async () => {
    fakeControlPlane((call) => (call.path.startsWith('/api/v1/nodes?') ? json(200, nodePage([])) : undefined));

    await renderSignedIn('/nodes');

    expect(await screen.findByText('No Agent has registered yet.')).toBeInTheDocument();
  });
});

describe('node detail', () => {
  it('shows the details of the node', async () => {
    fakeControlPlane();

    await renderSignedIn(`/nodes/${NODE_A}`);

    expect(await screen.findByRole('heading', { name: 'node-a', level: 1 })).toBeInTheDocument();
    expect(screen.getByText('host-a.internal', { selector: 'div,span' })).toBeInTheDocument();
    expect(screen.getByText('linux / amd64')).toBeInTheDocument();
    expect(screen.getByText('Ubuntu 24.04.1 LTS')).toBeInTheDocument();
    expect(screen.getByText('4 cores')).toBeInTheDocument();
    expect(screen.getByText('50 GiB free of 100 GiB')).toBeInTheDocument();
    const breadcrumbs = screen.getByRole('navigation', { name: 'Breadcrumbs' });
    expect(within(breadcrumbs).getAllByText('node-a')[0]).toBeInTheDocument();
  });

  it('reads the metrics of the window the operator picks', async () => {
    const { calls } = fakeControlPlane();
    const { user } = await renderSignedIn(`/nodes/${NODE_B}`);

    await screen.findByRole('heading', { name: 'node-b', level: 1 });
    expect(await screen.findByText(/^3 samples from/)).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: '24h' }));

    await waitFor(() =>
      expect(calls.map((call) => call.path)).toContain(`/api/v1/nodes/${NODE_B}/metrics?minutes=1440&limit=2000`),
    );
  });

  it('says when the window has more samples than shown', async () => {
    fakeControlPlane((call) =>
      call.path.includes('/metrics')
        ? json(200, { nodeId: NODE_A, from: '2026-12-29T09:15:00Z', to: '2026-12-29T10:15:00Z', truncated: true, samples: [] })
        : undefined,
    );

    await renderSignedIn(`/nodes/${NODE_A}`);

    expect(await screen.findByText('Only the newest 0 samples of this window are shown.')).toBeInTheDocument();
  });

  it('says when the node does not exist', async () => {
    fakeControlPlane((call) =>
      call.path === '/api/v1/nodes/0b0b0b0b-0000-4000-8000-000000000000'
        ? json(404, { status: 404, code: 'RESOURCE_NOT_FOUND', message: 'Node was not found' })
        : undefined,
    );

    await renderSignedIn('/nodes/0b0b0b0b-0000-4000-8000-000000000000');

    expect(await screen.findByText('Node not found')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'See all nodes' })).toBeInTheDocument();
  });

  it('treats a malformed node ID as not found', async () => {
    fakeControlPlane((call) =>
      call.path.startsWith('/api/v1/nodes/not-a-node')
        ? json(400, { status: 400, code: 'VALIDATION_FAILED', message: 'Invalid node ID' })
        : undefined,
    );

    await renderSignedIn('/nodes/not-a-node');

    expect(await screen.findByText('Node not found')).toBeInTheDocument();
  });
});

describe('dashboard links', () => {
  it('opens a node from the capacity table and from a node alert', async () => {
    fakeControlPlane();
    const { user } = await renderSignedIn('/');

    const capacity = await screen.findByRole('table', { name: /^Capacity/ });
    await user.click(await within(capacity).findByRole('link', { name: 'node-a' }));
    expect(await screen.findByRole('heading', { name: 'node-a', level: 1 })).toBeInTheDocument();

    await user.click(within(screen.getByRole('navigation', { name: 'Side navigation' })).getByRole('link', { name: 'Dashboard' }));
    const alerts = await screen.findByRole('table', { name: /^Alerts/ });
    await user.click(await within(alerts).findByRole('link', { name: 'node-b' }));
    expect(await screen.findByRole('heading', { name: 'node-b', level: 1 })).toBeInTheDocument();
  });
});
