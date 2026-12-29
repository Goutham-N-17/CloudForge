import { describe, expect, it, vi } from 'vitest';

import { fakeControlPlane, json, OPERATOR_TOKEN } from '../test/fakeApi';
import { ApiError, apiGet, NETWORK_ERROR } from './client';

describe('apiGet', () => {
  it('sends the token only in the Authorization header', async () => {
    const { calls, fetchMock } = fakeControlPlane();

    await apiGet('/api/v1/overview?days=1', OPERATOR_TOKEN);

    expect(calls[0]).toMatchObject({
      method: 'GET',
      path: '/api/v1/overview?days=1',
      authorization: `Bearer ${OPERATOR_TOKEN}`,
    });
    expect(calls[0]?.path).not.toContain(OPERATOR_TOKEN);
    const init = fetchMock.mock.calls[0]?.[1];
    expect(init?.credentials).toBe('omit');
    expect(init?.cache).toBe('no-store');
  });

  it('sends no Authorization header without a token', async () => {
    const { calls } = fakeControlPlane();

    await apiGet('/api/v1/health', null);

    expect(calls[0]?.authorization).toBeNull();
  });

  it('turns an error answer into an ApiError with its code and message', async () => {
    fakeControlPlane(() =>
      json(400, { status: 400, code: 'VALIDATION_FAILED', message: 'days must be from 1 to 90' }),
    );

    const failure = await apiGet('/api/v1/overview?days=0', OPERATOR_TOKEN).catch((e) => e);

    expect(failure).toBeInstanceOf(ApiError);
    expect(failure).toMatchObject({
      status: 400,
      code: 'VALIDATION_FAILED',
      message: 'days must be from 1 to 90',
    });
    expect((failure as ApiError).unauthorized).toBe(false);
  });

  it('marks a refused token as unauthorized', async () => {
    fakeControlPlane();

    const failure = await apiGet('/api/v1/overview', 'wrong').catch((e) => e);

    expect(failure).toMatchObject({ status: 401, code: 'AUTHENTICATION_FAILED' });
    expect((failure as ApiError).unauthorized).toBe(true);
  });

  it('names the status when the answer is not one of the Control Plane', async () => {
    fakeControlPlane(() => new Response('<html>Bad Gateway</html>', { status: 502 }));

    const failure = await apiGet('/api/v1/health', null).catch((e) => e);

    expect(failure).toMatchObject({
      status: 502,
      code: 'HTTP_502',
      message: 'The Control Plane answered 502.',
    });
  });

  it('reports an unreachable Control Plane as a network error', async () => {
    vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new TypeError('Failed to fetch')));

    const failure = await apiGet('/api/v1/health', null).catch((e) => e);

    expect(failure).toMatchObject({ status: 0, code: NETWORK_ERROR });
  });
});
