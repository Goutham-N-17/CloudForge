/**
 * Calls the Control Plane on the origin of the page. The operator
 * token goes only into the Authorization header; it is never put in
 * a URL, a cookie or browser storage.
 */

/** The error answer of the Control Plane (ApiErrorResponse). */
interface ErrorBody {
  status?: number;
  code?: string;
  message?: string;
}

export class ApiError extends Error {
  readonly status: number;
  readonly code: string;

  constructor(status: number, code: string, message: string) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
    this.code = code;
  }

  /** The token is missing, wrong, revoked or expired. */
  get unauthorized(): boolean {
    return this.status === 401;
  }
}

export const NETWORK_ERROR = 'NETWORK_ERROR';

export async function apiGet<T>(
  path: string,
  token: string | null,
  signal?: AbortSignal,
): Promise<T> {
  return request<T>('GET', path, token, undefined, signal);
}

/**
 * Sends a change. Creating, stopping and restarting take an
 * Idempotency-Key: the caller keeps one key per intended change, so a
 * retry of the same change is answered with the first result.
 */
export async function apiSend<T>(
  method: 'POST' | 'DELETE',
  path: string,
  token: string | null,
  options: { body?: unknown; idempotencyKey?: string } = {},
): Promise<T | null> {
  return request<T | null>(method, path, token, options.body, undefined, options.idempotencyKey);
}

async function request<T>(
  method: string,
  path: string,
  token: string | null,
  body: unknown,
  signal?: AbortSignal,
  idempotencyKey?: string,
): Promise<T> {
  const headers: Record<string, string> = { Accept: 'application/json' };
  if (idempotencyKey) {
    headers['Idempotency-Key'] = idempotencyKey;
  }
  if (token) {
    headers.Authorization = `Bearer ${token}`;
  }
  if (body !== undefined) {
    headers['Content-Type'] = 'application/json';
  }

  let response: Response;
  try {
    response = await fetch(path, {
      method,
      headers,
      body: body === undefined ? undefined : JSON.stringify(body),
      signal,
      cache: 'no-store',
      credentials: 'omit',
    });
  } catch (error) {
    if (signal?.aborted) {
      throw error;
    }
    throw new ApiError(0, NETWORK_ERROR, 'The Control Plane could not be reached.');
  }

  if (!response.ok) {
    throw await toError(response);
  }
  if (response.status === 204) {
    return null as T;
  }
  return (await response.json()) as T;
}

async function toError(response: Response): Promise<ApiError> {
  let body: ErrorBody = {};
  try {
    body = (await response.json()) as ErrorBody;
  } catch {
    // Not an answer of the Control Plane, for example a proxy page.
  }
  return new ApiError(
    response.status,
    typeof body.code === 'string' ? body.code : `HTTP_${response.status}`,
    typeof body.message === 'string'
      ? body.message
      : `The Control Plane answered ${response.status}.`,
  );
}
