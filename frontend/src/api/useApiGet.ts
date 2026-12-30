import { useCallback, useEffect, useState } from 'react';

import { useSession } from '../session/session';
import { ApiError, apiGet } from './client';

export interface ApiState<T> {
  data: T | null;
  error: ApiError | null;
  loading: boolean;
  reload: () => void;
}

export const SESSION_REFUSED =
  'The Control Plane refused the token, so you were signed out. Sign in again.';

/**
 * Reads one path of the Control Plane with the operator token and
 * reads it again on reload or when `refresh` changes. A refused token
 * ends the session. Without a path it reads nothing.
 */
export function useApiGet<T>(path: string | null, refresh = 0): ApiState<T> {
  const { token, signOut } = useSession();
  const [data, setData] = useState<T | null>(null);
  const [error, setError] = useState<ApiError | null>(null);
  const [loading, setLoading] = useState(path !== null);
  const [generation, setGeneration] = useState(0);

  const reload = useCallback(() => setGeneration((value) => value + 1), []);

  useEffect(() => {
    if (path === null) {
      setData(null);
      setError(null);
      setLoading(false);
      return;
    }
    const controller = new AbortController();
    setLoading(true);
    apiGet<T>(path, token, controller.signal)
      .then((value) => {
        setData(value);
        setError(null);
      })
      .catch((failure: unknown) => {
        if (controller.signal.aborted) {
          return;
        }
        if (failure instanceof ApiError) {
          if (failure.unauthorized) {
            signOut(SESSION_REFUSED);
            return;
          }
          setError(failure);
        } else {
          setError(new ApiError(0, 'UNEXPECTED', 'The answer could not be read.'));
        }
      })
      .finally(() => {
        if (!controller.signal.aborted) {
          setLoading(false);
        }
      });
    return () => controller.abort();
  }, [path, token, signOut, generation, refresh]);

  return { data, error, loading, reload };
}
