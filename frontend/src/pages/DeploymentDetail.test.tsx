import { screen, waitFor, within } from '@testing-library/react';
import { describe, expect, it } from 'vitest';

import { fakeControlPlane, json } from '../test/fakeApi';
import { DEPLOYMENT_ID, NODE_A, overview } from '../test/fixtures';
import { renderSignedIn } from '../test/renderApp';

const PAGE = `/deployments/${DEPLOYMENT_ID}`;

describe('application page', () => {
  it('shows the application, its formation and its latest activity', async () => {
    fakeControlPlane();

    await renderSignedIn(PAGE);

    expect(await screen.findByRole('heading', { name: 'shop/web', level: 1 })).toBeInTheDocument();
    expect(screen.getByText('Release v2 of nginx:alpine')).toBeInTheDocument();
    expect(screen.getByRole('tab', { name: 'Overview' })).toHaveAttribute('aria-selected', 'true');
    expect(screen.getByText('Status').nextElementSibling).toHaveTextContent('Running');
    expect(screen.getByText('Should be').nextElementSibling).toHaveTextContent('Running');
    expect(screen.getByText('Host 18080 → container 80')).toBeInTheDocument();
    expect(screen.getByText('0.5 cores')).toBeInTheDocument();
    expect(screen.getByText('256 MiB')).toBeInTheDocument();
    const feed = await screen.findByRole('list', { name: 'Activity' });
    expect(within(feed).getAllByRole('listitem').map((item) => item.querySelector('b, [class*="font-weight-bold"]')?.textContent ?? item.textContent)).toHaveLength(5);
    expect(within(feed).getByText('Start failed after 3 attempts')).toBeInTheDocument();
    expect(within(feed).getByText(/^IMAGE_PULL_FAILED · /)).toBeInTheDocument();
  });

  it('has the tabs of an application page', async () => {
    fakeControlPlane();

    await renderSignedIn(PAGE);

    await screen.findByRole('heading', { name: 'shop/web', level: 1 });
    expect(screen.getAllByRole('tab').map((tab) => tab.textContent)).toEqual([
      'Overview',
      'Resources',
      'Deploy',
      'Metrics',
      'Activity',
      'Access',
      'Settings',
    ]);
  });

  it('shows the reservation against the capacity of the node', async () => {
    fakeControlPlane();

    await renderSignedIn(`${PAGE}?tab=resources`);

    expect(await screen.findByText('0.5 cores of the 4 cores of node-a')).toBeInTheDocument();
    expect(screen.getByText('256 MiB of the 8 GiB of node-a')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'node-a' })).toHaveAttribute('href', `/nodes/${NODE_A}`);
  });

  it('deploys a new release of the application', async () => {
    const { calls } = fakeControlPlane();
    const { user } = await renderSignedIn(`${PAGE}?tab=deploy`);

    const image = await screen.findByLabelText(/^Image/);
    expect(screen.getByLabelText('Project')).toBeDisabled();
    expect(screen.getByLabelText('Application')).toBeDisabled();
    expect(image).toHaveValue('nginx:alpine');
    expect(screen.getByText(/v2 keeps running until you stop it/)).toBeInTheDocument();
    await user.clear(image);
    await user.type(image, 'nginx:1.29');
    await user.clear(screen.getByLabelText(/^Host port/));
    await user.type(screen.getByLabelText(/^Host port/), '18081');
    await user.click(screen.getByRole('button', { name: 'Deploy v3' }));

    await waitFor(() => expect(calls.some((call) => call.method === 'POST')).toBe(true));
    expect(calls.find((call) => call.method === 'POST')?.body).toEqual({
      project: 'shop',
      application: 'web',
      image: 'nginx:1.29',
      cpuMillicores: 500,
      memoryMib: 256,
      hostPort: 18081,
      containerPort: 80,
    });
  });

  it('shows the metrics of the node that runs the deployment', async () => {
    const { calls } = fakeControlPlane();

    await renderSignedIn(`${PAGE}?tab=metrics`);

    expect(await screen.findByText(/these are the metrics of node-a that runs this deployment/)).toBeInTheDocument();
    await waitFor(() =>
      expect(calls.map((call) => call.path)).toContain(`/api/v1/nodes/${NODE_A}/metrics?minutes=60&limit=2000`),
    );
  });

  it('lists the whole activity', async () => {
    const { calls } = fakeControlPlane();

    await renderSignedIn(`${PAGE}?tab=activity`);

    const table = await screen.findByRole('table');
    await within(table).findByText('Released v1');
    expect(within(table).getAllByRole('row')).toHaveLength(6);
    expect(calls.map((call) => call.path)).toContain(`/api/v1/deployments/${DEPLOYMENT_ID}/activity?limit=100`);
  });

  it('stops the deployment after confirmation, with an idempotency key', async () => {
    const { calls } = fakeControlPlane();
    const { user } = await renderSignedIn(`${PAGE}?tab=settings`);

    await user.click((await screen.findAllByRole('button', { name: 'Stop' }))[0]!);
    const dialog = await screen.findByRole('dialog');
    expect(within(dialog).getByText('Stop web?')).toBeInTheDocument();
    expect(calls.filter((call) => call.method === 'POST')).toHaveLength(0);
    await user.click(within(dialog).getByRole('button', { name: 'Stop' }));

    await waitFor(() => expect(calls.filter((call) => call.method === 'POST')).toHaveLength(1));
    const stop = calls.find((call) => call.method === 'POST');
    expect(stop?.path).toBe(`/api/v1/deployments/${DEPLOYMENT_ID}/stop`);
    expect(stop?.idempotencyKey).toMatch(/^[0-9a-f-]{36}$/);
  });

  it('shows why the Control Plane refused a restart and keeps the key for a retry', async () => {
    const { calls } = fakeControlPlane((call) =>
      call.method === 'POST'
        ? json(409, { status: 409, code: 'OPERATION_IN_PROGRESS', message: 'The last command has not finished' })
        : undefined,
    );
    const { user } = await renderSignedIn(`${PAGE}?tab=settings`);

    await user.click((await screen.findAllByRole('button', { name: 'Restart' }))[0]!);
    await user.click(within(await screen.findByRole('dialog')).getByRole('button', { name: 'Restart' }));
    expect(await screen.findByText('The last command has not finished (OPERATION_IN_PROGRESS)')).toBeInTheDocument();
    await user.click(screen.getAllByRole('button', { name: 'Restart' })[0]!);
    await user.click(within(await screen.findByRole('dialog')).getByRole('button', { name: 'Restart' }));

    await waitFor(() => expect(calls.filter((call) => call.method === 'POST')).toHaveLength(2));
    const posts = calls.filter((call) => call.method === 'POST');
    expect(posts[1]?.idempotencyKey).toBe(posts[0]?.idempotencyKey);
  });

  it('says when the deployment does not exist', async () => {
    fakeControlPlane((call) =>
      call.path.startsWith('/api/v1/deployments/0b0b0b0b')
        ? json(404, { status: 404, code: 'RESOURCE_NOT_FOUND', message: 'Deployment was not found' })
        : undefined,
    );

    await renderSignedIn('/deployments/0b0b0b0b-0000-4000-8000-000000000000');

    expect(await screen.findByText('Deployment not found')).toBeInTheDocument();
  });

  it('is opened from an alert of the dashboard', async () => {
    fakeControlPlane((call) =>
      call.path === '/api/v1/overview?days=14'
        ? json(200, overview({
            alerts: [{ severity: 'ERROR', kind: 'WORKLOAD_NOT_RUNNING', subjectId: DEPLOYMENT_ID, subject: 'shop/web', since: '2026-12-29T09:30:00Z' }],
            alertsTotal: 1,
          }))
        : undefined,
    );
    const { user } = await renderSignedIn('/');

    const alerts = await screen.findByRole('table', { name: /^Alerts/ });
    await user.click(await within(alerts).findByRole('link', { name: 'shop/web' }));

    expect(await screen.findByRole('heading', { name: 'shop/web', level: 1 })).toBeInTheDocument();
  });
});
