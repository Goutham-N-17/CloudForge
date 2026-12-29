import { Route, Routes } from 'react-router-dom';

import { Dashboard } from './pages/Dashboard';
import { NotFound } from './pages/NotFound';
import { SignIn } from './pages/SignIn';
import { useSession } from './session/session';

/** Without a token every path shows the sign-in page. */
export function App() {
  const { token } = useSession();

  if (token === null) {
    return <SignIn />;
  }

  return (
    <Routes>
      <Route path="/" element={<Dashboard />} />
      <Route path="*" element={<NotFound />} />
    </Routes>
  );
}
