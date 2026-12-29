import { useEffect, useState } from 'react';

import { useSession } from '../session/session';
import { ApiError, apiGet } from './client';
import { SESSION_REFUSED } from './useApiGet';

export interface ApiAllState<T> {
  /** The answer of each path that answered, by path. */
  data: Map<string, T>;
  /** The first failure, if any path failed. */
  error: ApiError | null;
  loading: boolean;
}

/**
 * Reads several paths side by side, for example the metrics of each
 * node of a chart. Paths that answer are kept even when another fails.
 * A refused token ends the session. `generation` reads them again.
 */
export function useApiGetAll<T>(paths: string[], generation = 0): ApiAllState<T> {
  const { token, signOut } = useSession();
  const [state, setState] = useState<ApiAllState<T>>({
    data: new Map(),
    error: null,
    loading: paths.length > 0,
  });
  const key = paths.join('\n');

  useEffect(() => {
    const wanted = key === '' ? [] : key.split('\n');
    const controller = new AbortController();
    setState((previous) => ({ ...previous, loading: wanted.length > 0 }));
    Promise.allSettled(wanted.map((path) => apiGet<T>(path, token, controller.signal))).then(
      (results) => {
        if (controller.signal.aborted) {
          return;
        }
        const data = new Map<string, T>();
        let error: ApiError | null = null;
        results.forEach((result, index) => {
          const path = wanted[index];
          if (path === undefined) {
            return;
          }
          if (result.status === 'fulfilled') {
            data.set(path, result.value);
          } else if (error === null) {
            error =
              result.reason instanceof ApiError
                ? result.reason
                : new ApiError(0, 'UNEXPECTED', 'The answer could not be read.');
          }
        });
        if (error !== null && (error as ApiError).unauthorized) {
          signOut(SESSION_REFUSED);
          return;
        }
        setState({ data, error, loading: false });
      },
    );
    return () => controller.abort();
  }, [key, token, signOut, generation]);

  return state;
}
