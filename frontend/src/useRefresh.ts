import { useCallback, useEffect, useState } from 'react';

/** Node metrics are sampled every 60 seconds, so pages refresh as often. */
export const REFRESH_INTERVAL_MS = 60_000;

/**
 * A counter that grows every interval and on request; pages pass it to
 * their reads so that they read again. `at` is when it last grew.
 */
export function useRefresh(intervalMs = REFRESH_INTERVAL_MS) {
  const [state, setState] = useState(() => ({ tick: 0, at: new Date() }));

  const refresh = useCallback(() => {
    setState((previous) => ({ tick: previous.tick + 1, at: new Date() }));
  }, []);

  useEffect(() => {
    const timer = window.setInterval(refresh, intervalMs);
    return () => window.clearInterval(timer);
  }, [refresh, intervalMs]);

  return { tick: state.tick, at: state.at, refresh };
}
