import { vi } from 'vitest';

import { metrics, node, NODE_A, NODE_B, NODE_B_RECORD, nodePage, overview } from './fixtures';

export const OPERATOR_TOKEN = 'operator-token-for-tests';

export interface Call {
  method: string;
  path: string;
  authorization: string | null;
  body: unknown;
}

type Handler = (call: Call) => Response | undefined;

export function json(status: number, body: unknown): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

export function refused(path: string): Response {
  return json(401, {
    timestamp: '2026-12-29T00:00:00Z',
    status: 401,
    code: 'AUTHENTICATION_FAILED',
    message: 'Operator authentication failed',
    path,
  });
}

/**
 * A Control Plane in the test: the handlers answer the calls they
 * know, an operator-only path refuses any other token, and every call
 * is recorded.
 */
export function fakeControlPlane(...handlers: Handler[]) {
  const calls: Call[] = [];
  const fetchMock = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
    const headers = new Headers(init?.headers);
    const call: Call = {
      method: init?.method ?? 'GET',
      path: typeof input === 'string' ? input : input.toString(),
      authorization: headers.get('Authorization'),
      body: typeof init?.body === 'string' ? JSON.parse(init.body) : undefined,
    };
    calls.push(call);
    for (const handler of handlers) {
      const response = handler(call);
      if (response !== undefined) {
        return response;
      }
    }
    if (call.path === '/api/v1/health') {
      return json(200, {
        service: 'CloudForge Control Plane',
        status: 'UP',
        version: '1.0.0',
        timestamp: '2026-12-29T00:00:00Z',
      });
    }
    if (call.authorization !== `Bearer ${OPERATOR_TOKEN}`) {
      return refused(call.path);
    }
    if (call.path.startsWith('/api/v1/overview')) {
      return json(200, overview());
    }
    const metricsPath = /^\/api\/v1\/nodes\/([^/?]+)\/metrics/.exec(call.path);
    if (metricsPath?.[1]) {
      return json(200, metrics(metricsPath[1]));
    }
    if (call.path.startsWith('/api/v1/nodes?')) {
      return json(200, nodePage([node(), NODE_B_RECORD]));
    }
    if (call.path === `/api/v1/nodes/${NODE_A}`) {
      return json(200, node());
    }
    if (call.path === `/api/v1/nodes/${NODE_B}`) {
      return json(200, NODE_B_RECORD);
    }
    return json(404, { status: 404, code: 'RESOURCE_NOT_FOUND', message: 'Not found' });
  });
  vi.stubGlobal('fetch', fetchMock);
  return { calls, fetchMock };
}
