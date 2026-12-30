import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';

import { App, loadPages } from '../App';
import { SessionProvider } from '../session/session';
import { OPERATOR_TOKEN } from './fakeApi';

// The pages load lazily in the browser; the tests load them once up
// front, so a test waits for its page, not for the first import.
await loadPages();

export function renderApp(path = '/') {
  const user = userEvent.setup();
  const view = render(
    <SessionProvider>
      <MemoryRouter initialEntries={[path]}>
        <App />
      </MemoryRouter>
    </SessionProvider>,
  );
  return { user, ...view };
}

/** Renders the app and signs in with the operator token. */
export async function renderSignedIn(path = '/') {
  const rendered = renderApp(path);
  await rendered.user.type(screen.getByLabelText('Operator token'), OPERATOR_TOKEN);
  await rendered.user.click(screen.getByRole('button', { name: 'Sign in' }));
  await screen.findByRole('button', { name: 'Sign out' });
  return rendered;
}
