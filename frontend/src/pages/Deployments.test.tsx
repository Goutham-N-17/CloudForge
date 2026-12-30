import { screen, waitFor, within } from '@testing-library/react';
import { describe, expect, it } from 'vitest';

import { newIdempotencyKey } from '../api/useApiAction';
import { fakeControlPlane, json } from '../test/fakeApi';
import { deployment, DEPLOYMENT_ID, NODE_A } from '../test/fixtures';
import { renderSignedIn } from '../test/renderApp';

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/;

describe('deployment list', () => {
  it('lists the deployments with their status, release, image and port', async () => {
    const { calls } = fakeControlPlane();

    await renderSignedIn('/deployments');

    const table = await screen.findByRole('table');
    await within(table).findAllByRole('link', { name: 'web' });
    const rows = within(table).getAllByRole('row');
    expect(rows).toHaveLength(3);
    expect(rows[1]).toHaveTextContent('shop');
    expect(rows[1]).toHaveTextContent('Running');
    expect(rows[1]).toHaveTextContent('v2');
    expect(rows[1]).toHaveTextContent('nginx:alpine');
    expect(rows[1]).toHaveTextContent('18080 → 80');
    expect(rows[2]).toHaveTextContent('Stopped');
    expect(calls.map((call) => call.path)).toContain('/api/v1/deployments?limit=25');
  });

  it('reads the deployments of one project', async () => {
    const { calls } = fakeControlPlane();
    const { user } = await renderSignedIn('/deployments');

    await screen.findAllByRole('link', { name: 'web' });
    await user.click(screen.getByRole('button', { name: /Project/ }));
    await user.click(await screen.findByRole('option', { name: 'blog' }));

    await waitFor(() => expect(calls.map((call) => call.path)).toContain('/api/v1/deployments?limit=25&project=blog'));
  });

  it('reads the next page from the key of the last one', async () => {
    const { calls } = fakeControlPlane((call) =>
      call.path === '/api/v1/deployments?limit=25'
        ? json(200, { deployments: [deployment()], nextBefore: DEPLOYMENT_ID })
        : call.path.startsWith('/api/v1/deployments?') && call.path.includes('before=')
          ? json(200, { deployments: [deployment({ application: 'api', deploymentId: NODE_A })], nextBefore: null })
          : undefined,
    );
    const { user } = await renderSignedIn('/deployments');

    await screen.findByRole('link', { name: 'web' });
    await user.click(screen.getByRole('button', { name: 'Next page' }));

    expect(await screen.findByRole('link', { name: 'api' })).toBeInTheDocument();
    expect(calls.map((call) => call.path)).toContain(`/api/v1/deployments?limit=25&before=${DEPLOYMENT_ID}`);
    await user.click(screen.getByRole('button', { name: 'Previous page' }));
    expect(await screen.findByRole('link', { name: 'web' })).toBeInTheDocument();
  });

  it('offers to create the first deployment', async () => {
    fakeControlPlane((call) =>
      call.path.startsWith('/api/v1/deployments?') ? json(200, { deployments: [], nextBefore: null }) : undefined,
    );
    const { user } = await renderSignedIn('/deployments');

    expect(await screen.findByText('Nothing has been deployed yet.')).toBeInTheDocument();
    await user.click(screen.getAllByRole('button', { name: 'Create deployment' })[0]!);

    expect(await screen.findByRole('heading', { name: 'Create deployment', level: 1 })).toBeInTheDocument();
  });
});

describe('create deployment', () => {
  it('points at the fields that break a rule and sends nothing', async () => {
    const { calls } = fakeControlPlane();
    const { user } = await renderSignedIn('/deployments/new');

    await user.click(await screen.findByRole('button', { name: 'Deploy' }));

    expect(screen.getAllByText('1 to 63 lowercase letters, digits or inner hyphens.')).toHaveLength(2);
    expect(screen.getByText('Enter an image with a tag or a digest, for example nginx:alpine.')).toBeInTheDocument();
    expect(calls.filter((call) => call.method === 'POST')).toHaveLength(0);
  });

  it('deploys with an idempotency key and opens the new deployment', async () => {
    const { calls } = fakeControlPlane();
    const { user } = await renderSignedIn('/deployments/new');

    await user.type(await screen.findByLabelText('Project'), 'shop');
    await user.type(screen.getByLabelText('Application'), 'web');
    await user.type(screen.getByLabelText(/^Image/), 'nginx:alpine');
    await user.type(screen.getByLabelText(/^Host port/), '18080');
    await user.type(screen.getByLabelText(/^Container port/), '80');
    await user.click(screen.getByRole('button', { name: 'Deploy' }));

    expect(await screen.findByRole('heading', { name: 'shop/web', level: 1 })).toBeInTheDocument();
    const post = calls.find((call) => call.method === 'POST');
    expect(post?.path).toBe('/api/v1/deployments');
    expect(post?.idempotencyKey).toMatch(UUID);
    expect(post?.body).toEqual({
      project: 'shop',
      application: 'web',
      image: 'nginx:alpine',
      cpuMillicores: 250,
      memoryMib: 128,
      hostPort: 18080,
      containerPort: 80,
    });
  });

  it('shows the refusal of the Control Plane and retries the same content with the same key', async () => {
    let refuse = true;
    const { calls } = fakeControlPlane((call) =>
      call.method === 'POST' && refuse
        ? json(409, { status: 409, code: 'NO_SUITABLE_NODE', message: 'No node fits: 1 without enough memory' })
        : undefined,
    );
    const { user } = await renderSignedIn('/deployments/new');

    await user.type(await screen.findByLabelText('Project'), 'shop');
    await user.type(screen.getByLabelText('Application'), 'web');
    await user.type(screen.getByLabelText(/^Image/), 'nginx:alpine');
    await user.click(screen.getByRole('button', { name: 'Deploy' }));

    expect((await screen.findAllByText('No node fits: 1 without enough memory (NO_SUITABLE_NODE)'))[0]).toBeInTheDocument();
    refuse = false;
    await user.click(screen.getByRole('button', { name: 'Deploy' }));
    await screen.findByRole('heading', { name: 'shop/web', level: 1 });

    const posts = calls.filter((call) => call.method === 'POST');
    expect(posts).toHaveLength(2);
    expect(posts[1]?.idempotencyKey).toBe(posts[0]?.idempotencyKey);
  });

  it('uses a new key when the content changes after a refusal', async () => {
    const { calls } = fakeControlPlane((call) =>
      call.method === 'POST'
        ? json(409, { status: 409, code: 'NO_SUITABLE_NODE', message: 'No node fits' })
        : undefined,
    );
    const { user } = await renderSignedIn('/deployments/new');

    await user.type(await screen.findByLabelText('Project'), 'shop');
    await user.type(screen.getByLabelText('Application'), 'web');
    await user.type(screen.getByLabelText(/^Image/), 'nginx:alpine');
    await user.click(screen.getByRole('button', { name: 'Deploy' }));
    await screen.findAllByText(/No node fits/);
    await user.clear(screen.getByLabelText(/^Memory/));
    await user.type(screen.getByLabelText(/^Memory/), '64');
    await user.click(screen.getByRole('button', { name: 'Deploy' }));

    await waitFor(() => expect(calls.filter((call) => call.method === 'POST')).toHaveLength(2));
    const posts = calls.filter((call) => call.method === 'POST');
    expect(posts[1]?.idempotencyKey).not.toBe(posts[0]?.idempotencyKey);
  });

  it('makes random version 4 keys', () => {
    const keys = new Set(Array.from({ length: 50 }, () => newIdempotencyKey()));
    expect(keys.size).toBe(50);
    for (const key of keys) {
      expect(key).toMatch(UUID);
    }
  });
});
