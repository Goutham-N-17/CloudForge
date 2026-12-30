import { useCallback, useState } from 'react';

import { useSession } from '../session/session';
import { ApiError, apiSend } from './client';
import { SESSION_REFUSED } from './useApiGet';

export interface ApiAction<T> {
  run: (
    method: 'POST' | 'DELETE',
    path: string,
    options?: { body?: unknown; idempotencyKey?: string },
  ) => Promise<T | null | undefined>;
  busy: boolean;
  error: ApiError | null;
  clearError: () => void;
}

/**
 * Sends one change at a time with the operator token. It answers the
 * result, or undefined after a failure, which stays in `error`. A
 * refused token ends the session.
 */
export function useApiAction<T>(): ApiAction<T> {
  const { token, signOut } = useSession();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<ApiError | null>(null);

  const run = useCallback<ApiAction<T>['run']>(
    async (method, path, options = {}) => {
      setBusy(true);
      setError(null);
      try {
        return await apiSend<T>(method, path, token, options);
      } catch (failure) {
        if (failure instanceof ApiError && failure.unauthorized) {
          signOut(SESSION_REFUSED);
          return undefined;
        }
        setError(
          failure instanceof ApiError ? failure : new ApiError(0, 'UNEXPECTED', 'The answer could not be read.'),
        );
        return undefined;
      } finally {
        setBusy(false);
      }
    },
    [token, signOut],
  );

  const clearError = useCallback(() => setError(null), []);

  return { run, busy, error, clearError };
}

/**
 * A fresh random UUID (version 4) for one intended change. Built from
 * getRandomValues, which unlike randomUUID also exists on a page served
 * over plain HTTP from another host than localhost.
 */
export function newIdempotencyKey(): string {
  const bytes = crypto.getRandomValues(new Uint8Array(16));
  bytes[6] = ((bytes[6] ?? 0) & 0x0f) | 0x40;
  bytes[8] = ((bytes[8] ?? 0) & 0x3f) | 0x80;
  const hex = Array.from(bytes, (byte) => byte.toString(16).padStart(2, '0')).join('');
  return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`;
}
