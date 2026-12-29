import { screen, within } from '@testing-library/react';
import { describe, expect, it } from 'vitest';

import { TOKEN_CHECK_PATH } from './pages/SignIn';
import { fakeControlPlane, json, OPERATOR_TOKEN, refused } from './test/fakeApi';
import { renderApp, renderSignedIn } from './test/renderApp';

describe('sign-in', () => {
  it('shows the sign-in page on every path without a token', async () => {
    const { calls } = fakeControlPlane();

    renderApp('/nodes');

    expect(screen.getByRole('heading', { name: 'CloudForge' })).toBeInTheDocument();
    expect(screen.getByLabelText('Operator token')).toHaveAttribute('type', 'password');
    expect(screen.queryByRole('button', { name: 'Sign out' })).not.toBeInTheDocument();
    expect(calls).toHaveLength(0);
  });

  it('asks for a token before calling the Control Plane', async () => {
    const { calls } = fakeControlPlane();
    const { user } = renderApp();

    await user.click(screen.getByRole('button', { name: 'Sign in' }));

    expect(await screen.findByText('Enter the operator token.')).toBeInTheDocument();
    expect(calls).toHaveLength(0);
  });

  it('keeps the sign-in page when the Control Plane refuses the token', async () => {
    const { calls } = fakeControlPlane();
    const { user } = renderApp();

    await user.type(screen.getByLabelText('Operator token'), 'not-the-token');
    await user.click(screen.getByRole('button', { name: 'Sign in' }));

    expect(await screen.findByText('The Control Plane refused this token.')).toBeInTheDocument();
    expect(calls).toEqual([
      expect.objectContaining({ path: TOKEN_CHECK_PATH, authorization: 'Bearer not-the-token' }),
    ]);
    expect(screen.queryByRole('button', { name: 'Sign out' })).not.toBeInTheDocument();
  });

  it('shows why the token could not be checked when the Control Plane is down', async () => {
    fakeControlPlane(() => new Response('', { status: 502 }));
    const { user } = renderApp();

    await user.type(screen.getByLabelText('Operator token'), OPERATOR_TOKEN);
    await user.click(screen.getByRole('button', { name: 'Sign in' }));

    expect(await screen.findByText('The Control Plane answered 502.')).toBeInTheDocument();
  });

  it('opens the dashboard with the operator token and stores it nowhere', async () => {
    fakeControlPlane();

    await renderSignedIn();

    expect(await screen.findByRole('heading', { name: 'Dashboard', level: 1 })).toBeInTheDocument();
    expect(window.localStorage.length).toBe(0);
    expect(window.sessionStorage.length).toBe(0);
    expect(document.cookie).toBe('');
    expect(document.body.innerHTML).not.toContain(OPERATOR_TOKEN);
  });

  it('signs out on request', async () => {
    fakeControlPlane();
    const { user } = await renderSignedIn();

    await user.click(screen.getByRole('button', { name: 'Sign out' }));

    expect(screen.getByLabelText('Operator token')).toHaveValue('');
    expect(screen.queryByRole('button', { name: 'Sign out' })).not.toBeInTheDocument();
  });

  it('signs out and says why when a later request is refused', async () => {
    // The token passes the check, then a read of the page is refused,
    // as when the token is replaced on the Control Plane meanwhile.
    fakeControlPlane((call) => (call.path === '/api/v1/health' ? refused(call.path) : undefined));
    const { user } = renderApp();

    await user.type(screen.getByLabelText('Operator token'), OPERATOR_TOKEN);
    await user.click(screen.getByRole('button', { name: 'Sign in' }));

    expect(
      await screen.findByText(/The Control Plane refused the token, so you were signed out/),
    ).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Sign out' })).not.toBeInTheDocument();
  });
});

describe('shell', () => {
  it('shows the navigation, the breadcrumbs and the health of the Control Plane', async () => {
    fakeControlPlane();

    await renderSignedIn();

    const navigation = screen.getByRole('navigation', { name: 'Side navigation' });
    expect(within(navigation).getByRole('link', { name: 'Dashboard' })).toBeInTheDocument();
    const breadcrumbs = screen.getByRole('navigation', { name: 'Breadcrumbs' });
    expect(within(breadcrumbs).getAllByText('CloudForge')[0]).toBeInTheDocument();
    expect(await screen.findByText('Operating normally')).toBeInTheDocument();
    expect(screen.getByText('1.0.0')).toBeInTheDocument();
  });

  it('shows when the Control Plane does not answer its health', async () => {
    fakeControlPlane((call) =>
      call.path === '/api/v1/health'
        ? json(503, { status: 503, code: 'UNAVAILABLE', message: 'Service unavailable' })
        : undefined,
    );

    await renderSignedIn();

    expect(await screen.findByText('Service unavailable')).toBeInTheDocument();
  });

  it('shows a page for an unknown path', async () => {
    fakeControlPlane();

    await renderSignedIn('/no-such-page');

    expect(await screen.findByRole('heading', { name: 'Page not found' })).toBeInTheDocument();
  });
});
