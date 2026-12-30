import { vi } from 'vitest';

import {
  activity,
  auditPage,
  databasePage,
  deployment,
  DEPLOYMENT_ID,
  ISSUED_TOKEN,
  metrics,
  node,
  NODE_A,
  NODE_B,
  NODE_B_RECORD,
  nodePage,
  OLDER_DEPLOYMENT_ID,
  overview,
  projectPage,
  storagePool,
  tokenList,
} from './fixtures';

export const OPERATOR_TOKEN = 'operator-token-for-tests';

export interface Call {
  method: string;
  path: string;
  authorization: string | null;
  idempotencyKey: string | null;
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
      idempotencyKey: headers.get('Idempotency-Key'),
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
    if (call.path.startsWith('/api/v1/projects?')) {
      return json(200, projectPage());
    }
    if (call.method === 'GET' && /^\/api\/v1\/projects\/[^/]+\/databases\?/.test(call.path)) {
      return json(200, databasePage());
    }
    if (call.method === 'POST' && /^\/api\/v1\/projects\/[^/]+\/databases$/.test(call.path)) {
      return json(202, { ...databasePage().databases[0], status: 'REQUESTED' });
    }
    if (call.method === 'DELETE' && /^\/api\/v1\/projects\/[^/]+\/databases\/[^/]+$/.test(call.path)) {
      return json(202, { ...databasePage().databases[0], status: 'DELETING' });
    }
    if (call.path === '/api/v1/provisioning/storage') {
      return json(200, storagePool());
    }
    if (call.method === 'GET' && /^\/api\/v1\/projects\/[^/]+\/tokens$/.test(call.path)) {
      return json(200, tokenList());
    }
    if (call.method === 'POST' && /^\/api\/v1\/projects\/[^/]+\/tokens$/.test(call.path)) {
      return json(201, { tokenId: '7a8b9c0d-1e2f-4a3b-8c4d-5e6f7a8b9c0d', project: 'shop', token: ISSUED_TOKEN, createdAt: '2026-12-29T10:00:00Z', expiresAt: '2027-01-28T10:00:00Z' });
    }
    if (call.method === 'DELETE' && /^\/api\/v1\/projects\/[^/]+\/tokens\/[^/]+$/.test(call.path)) {
      return new Response(null, { status: 204 });
    }
    if (call.path.startsWith('/api/v1/audit/events?')) {
      return json(200, auditPage());
    }
    if (call.method === 'GET' && call.path.startsWith('/api/v1/deployments?')) {
      return json(200, {
        deployments: [deployment(), deployment({ deploymentId: OLDER_DEPLOYMENT_ID, releaseNumber: 1, image: 'nginx:1.27', desiredState: 'STOPPED', observedState: 'EXITED' })],
        nextBefore: null,
      });
    }
    const deploymentPath = /^\/api\/v1\/deployments\/([0-9a-f-]{36})(\/activity)?/.exec(call.path);
    if (call.method === 'GET' && deploymentPath?.[1]) {
      const deploymentId = deploymentPath[1];
      return deploymentPath[2]
        ? json(200, { ...activity(), deploymentId })
        : json(200, deployment(deploymentId === DEPLOYMENT_ID ? {} : { deploymentId, releaseNumber: 3 }));
    }
    if (call.method === 'POST' && call.path === '/api/v1/deployments') {
      return json(201, deployment({ deploymentId: '0f0e0d0c-0b0a-4908-8706-050403020100', releaseNumber: 3 }));
    }
    if (call.method === 'POST' && /^\/api\/v1\/deployments\/[^/]+\/(stop|restart)$/.test(call.path)) {
      return json(202, deployment({ lastOperation: null }));
    }
    return json(404, { status: 404, code: 'RESOURCE_NOT_FOUND', message: 'Not found' });
  });
  vi.stubGlobal('fetch', fetchMock);
  return { calls, fetchMock };
}
