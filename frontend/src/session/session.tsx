import { createContext, useCallback, useContext, useMemo, useState, type ReactNode } from 'react';

/**
 * The operator token of this page. It lives only in memory: reloading
 * or closing the page signs out, and nothing is written to browser
 * storage or cookies.
 */
interface Session {
  token: string | null;
  /** Why the last session ended, shown on the sign-in page. */
  endedBecause: string | null;
  signIn: (token: string) => void;
  signOut: (reason?: string) => void;
}

const SessionContext = createContext<Session | null>(null);

export function SessionProvider({ children }: { children: ReactNode }) {
  const [token, setToken] = useState<string | null>(null);
  const [endedBecause, setEndedBecause] = useState<string | null>(null);

  const signIn = useCallback((value: string) => {
    setEndedBecause(null);
    setToken(value);
  }, []);

  const signOut = useCallback((reason?: string) => {
    setEndedBecause(reason ?? null);
    setToken(null);
  }, []);

  const session = useMemo(
    () => ({ token, endedBecause, signIn, signOut }),
    [token, endedBecause, signIn, signOut],
  );

  return <SessionContext value={session}>{children}</SessionContext>;
}

export function useSession(): Session {
  const session = useContext(SessionContext);
  if (session === null) {
    throw new Error('useSession needs a SessionProvider');
  }
  return session;
}
