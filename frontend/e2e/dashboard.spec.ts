import { expect, test as base, type Page } from '@playwright/test';

/**
 * The dashboard in a real browser against the release stack: the
 * pages, the data the verification created through the command-line
 * client, the token held in page memory only, and no page error or
 * breach of the content security policy that nginx sends.
 */

const TOKEN = process.env.CLOUDFORGE_E2E_TOKEN ?? '';
const NODE = process.env.CLOUDFORGE_E2E_NODE ?? '';

// Chromium reports every refused request on the console; only the
// test that signs in with a wrong token expects that.
const REFUSED_TOKEN = /Failed to load resource: the server responded with a status of 401/;

interface Problems {
  violations: string[];
  pageErrors: string[];
  consoleErrors: string[];
}

declare global {
  interface Window {
    cspViolations?: string[];
  }
}

// Every test checks the browser after it ran, whether or not it names
// the fixture.
const test = base.extend<{ allowedConsole: RegExp | null; browserChecks: void }>({
  allowedConsole: [null, { option: true }],
  browserChecks: [
    async ({ page, allowedConsole }, use) => {
      const problems: Problems = { violations: [], pageErrors: [], consoleErrors: [] };
      await page.addInitScript(() => {
        window.cspViolations = [];
        document.addEventListener('securitypolicyviolation', (event) => {
          window.cspViolations?.push(`${event.effectiveDirective} ${event.blockedURI}`);
        });
      });
      page.on('pageerror', (error) => problems.pageErrors.push(error.message));
      page.on('console', (message) => {
        if (message.type() === 'error' && !(allowedConsole && allowedConsole.test(message.text()))) {
          problems.consoleErrors.push(message.text());
        }
      });
      await use();
      if (!page.isClosed()) {
        problems.violations.push(...(await page.evaluate(() => window.cspViolations ?? [])));
      }
      expect(problems.violations, 'content security policy violations').toEqual([]);
      expect(problems.pageErrors, 'page errors').toEqual([]);
      expect(problems.consoleErrors, 'console errors').toEqual([]);
    },
    { auto: true },
  ],
});

test.beforeAll(() => {
  expect(TOKEN, 'CLOUDFORGE_E2E_TOKEN holds the operator token').not.toBe('');
  expect(NODE, 'CLOUDFORGE_E2E_NODE names the enrolled node').not.toBe('');
});

async function signIn(page: Page, path = '/') {
  await page.goto(path);
  await page.getByLabel('Operator token').fill(TOKEN);
  await page.getByRole('button', { name: 'Sign in' }).click();
  await expect(page.getByRole('button', { name: 'Sign out' })).toBeVisible();
}

async function screenshot(page: Page, name: string) {
  await page.screenshot({ path: test.info().outputPath(`${name}.png`), fullPage: true });
}

function navigation(page: Page) {
  return page.getByRole('navigation', { name: 'Side navigation' });
}

test.describe('refused token', () => {
  test.use({ allowedConsole: REFUSED_TOKEN });

  test('refuses a wrong token and keeps the sign-in page', async ({ page }) => {
    await page.goto('/');
    await expect(page.getByRole('heading', { name: 'CloudForge' })).toBeVisible();
    await page.getByLabel('Operator token').fill('not-the-operator-token');
    await page.getByRole('button', { name: 'Sign in' }).click();
    await expect(page.getByText('The Control Plane refused this token.')).toBeVisible();
    await expect(page.getByRole('button', { name: 'Sign out' })).toHaveCount(0);
  });
});

test('signs in and shows the dashboard with the enrolled node', async ({ page }) => {
  await signIn(page);
  await expect(page.getByRole('heading', { level: 1, name: 'Dashboard' })).toBeVisible();
  await expect(page.getByRole('link', { name: NODE }).first()).toBeVisible();
  await screenshot(page, 'dashboard');
});

test('keeps the token in the memory of the page only', async ({ page, context }) => {
  await signIn(page);
  const stored = await page.evaluate(() => ({
    local: window.localStorage.length,
    session: window.sessionStorage.length,
    cookie: document.cookie,
  }));
  expect(stored).toEqual({ local: 0, session: 0, cookie: '' });
  expect(await context.cookies()).toEqual([]);
  await page.reload();
  await expect(page.getByLabel('Operator token')).toBeVisible();
  await expect(page.getByRole('button', { name: 'Sign out' })).toHaveCount(0);
});

test('lists the node and opens its page', async ({ page }) => {
  await signIn(page);
  await navigation(page).getByRole('link', { name: 'Nodes' }).click();
  await expect(page).toHaveURL(/\/nodes$/);
  await page.getByRole('link', { name: NODE }).click();
  await expect(page.getByRole('heading', { level: 1, name: NODE })).toBeVisible();
  await screenshot(page, 'node');
});

test('opens the application page and each of its tabs', async ({ page }) => {
  await signIn(page);
  await navigation(page).getByRole('link', { name: 'Deployments' }).click();
  await expect(page.getByRole('heading', { level: 1, name: /Deployments/ })).toBeVisible();
  await page.getByRole('link', { name: 'web', exact: true }).first().click();
  await expect(page.getByRole('heading', { level: 1, name: 'release/web' })).toBeVisible();
  await screenshot(page, 'application');

  const tabs = page.getByRole('tablist', { name: 'Sections of the application' });
  for (const name of ['Resources', 'Deploy', 'Metrics', 'Activity', 'Access', 'Settings', 'Overview']) {
    await tabs.getByRole('tab', { name }).click();
    await expect(tabs.getByRole('tab', { name })).toHaveAttribute('aria-selected', 'true');
  }

  await tabs.getByRole('tab', { name: 'Activity' }).click();
  await expect(page).toHaveURL(/tab=activity/);
  await expect(page.getByRole('row').nth(1)).toBeVisible();
  await screenshot(page, 'activity');
});

test('lists the project and the audit events of its database', async ({ page }) => {
  await signIn(page);
  await navigation(page).getByRole('link', { name: 'Projects' }).click();
  await expect(page.getByRole('rowheader', { name: 'release', exact: true })).toBeVisible();
  await screenshot(page, 'projects');

  await navigation(page).getByRole('link', { name: 'Audit' }).click();
  await expect(page.getByRole('rowheader', { name: 'Database create' }).first()).toBeVisible();
  await expect(page.getByRole('rowheader', { name: 'Database delete' }).first()).toBeVisible();
  await screenshot(page, 'audit');
});

test('signs in on the address of a page and stays on that page', async ({ page }) => {
  await signIn(page, '/databases');
  await expect(page).toHaveURL(/\/databases$/);
  await expect(page.getByRole('heading', { level: 1, name: 'Databases' })).toBeVisible();
  await screenshot(page, 'databases');
});

test('shows the page of an unknown address and signs out', async ({ page }) => {
  await signIn(page, '/no-such-page');
  await expect(page.getByRole('heading', { level: 1, name: 'Page not found' })).toBeVisible();
  await page.getByRole('link', { name: 'Go to the dashboard' }).click();
  await expect(page.getByRole('heading', { level: 1, name: 'Dashboard' })).toBeVisible();
  await page.getByRole('button', { name: 'Sign out' }).click();
  await expect(page.getByLabel('Operator token')).toBeVisible();
});
