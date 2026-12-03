import { chromium, firefox, webkit, request } from '@playwright/test';
import { browserLaunchOptions } from './playwright-browser-runtime.mjs';

export const ROLE_ACCOUNTS = Object.freeze({
  USER: Object.freeze({
    username: 'qa-primary-user',
    password: 'qa-primary-user-password-2026',
    roles: ['USER']
  }),
  ARCHITECT: Object.freeze({
    username: 'qa-primary-architect',
    password: 'qa-primary-architect-password-2026',
    roles: ['USER', 'ARCHITECT']
  }),
  ADMIN: Object.freeze({
    username: 'admin',
    password: 'ui-primary-admin-password',
    roles: ['USER', 'ARCHITECT', 'ADMIN']
  })
});

const SUCCESSFUL_PROVISIONING_STATUSES = new Set([200, 201, 409]);
const STARTUP_TRANSIENT_PROVISIONING_STATUSES = new Set([401, 503]);
const DEFAULT_PROVISIONING_MAX_ATTEMPTS = 30;
const DEFAULT_PROVISIONING_RETRY_DELAY_MS = 1_000;

export function basicAuthorization(username, password) {
  return `Basic ${Buffer.from(`${username}:${password}`, 'utf8').toString('base64')}`;
}

export async function provisionRoleAccount(api, account, {
  maxAttempts = DEFAULT_PROVISIONING_MAX_ATTEMPTS,
  retryDelayMs = DEFAULT_PROVISIONING_RETRY_DELAY_MS,
  sleep = delay => new Promise(resolve => setTimeout(resolve, delay))
} = {}) {
  if (!Number.isInteger(maxAttempts) || maxAttempts < 1) {
    throw new TypeError('maxAttempts must be a positive integer');
  }
  if (!Number.isFinite(retryDelayMs) || retryDelayMs < 0) {
    throw new TypeError('retryDelayMs must be a non-negative number');
  }

  for (let attempt = 1; attempt <= maxAttempts; attempt++) {
    const response = await api.post('/api/admin/users', {
      data: {
        username: account.username,
        password: account.password,
        displayName: `QA ${account.roles.at(-1)}`,
        email: `${account.username}@example.invalid`,
        roles: account.roles
      }
    });
    const status = response.status();
    if (SUCCESSFUL_PROVISIONING_STATUSES.has(status)) return;

    const body = await response.text();
    const retryable = STARTUP_TRANSIENT_PROVISIONING_STATUSES.has(status);
    if (!retryable || attempt === maxAttempts) {
      const attemptLabel = attempt === 1 ? '1 attempt' : `${attempt} attempts`;
      throw new Error(
        `Unable to provision ${account.username} after ${attemptLabel}: ${status} ${body}`
      );
    }
    await sleep(retryDelayMs);
  }
}

export async function provisionRoleAccounts({ baseUrl, adminUsername, adminPassword }) {
  const api = await request.newContext({
    baseURL: baseUrl,
    extraHTTPHeaders: {
      Authorization: basicAuthorization(adminUsername, adminPassword)
    }
  });
  try {
    for (const account of [ROLE_ACCOUNTS.USER, ROLE_ACCOUNTS.ARCHITECT]) {
      await provisionRoleAccount(api, account);
    }
  } finally {
    await api.dispose();
  }
}

export async function openRoleSession({
  baseUrl,
  role,
  browserName = 'chromium',
  viewport = { width: 1440, height: 1000 },
  adminUsername = 'admin',
  adminPassword = ROLE_ACCOUNTS.ADMIN.password,
  forcedColors = false,
  reducedMotion = true,
  initScript
}) {
  const browserType = { chromium, firefox, webkit }[browserName];
  if (!browserType) throw new Error(`Unsupported browser: ${browserName}`);
  if (!ROLE_ACCOUNTS[role]) throw new Error(`Unsupported role: ${role}`);

  await provisionRoleAccounts({ baseUrl, adminUsername, adminPassword });

  const account = role === 'ADMIN'
    ? { ...ROLE_ACCOUNTS.ADMIN, username: adminUsername, password: adminPassword }
    : ROLE_ACCOUNTS[role];
  const browser = await browserType.launch(browserLaunchOptions(browserName));
  const context = await browser.newContext({
    viewport,
    reducedMotion: reducedMotion ? 'reduce' : 'no-preference',
    forcedColors: forcedColors ? 'active' : 'none',
    acceptDownloads: true
  });
  if (initScript) await context.addInitScript(initScript);
  const page = await context.newPage();

  await page.goto(`${baseUrl}/login`, { waitUntil: 'networkidle' });
  await page.locator('input[name="username"]').fill(account.username);
  await page.locator('input[name="password"]').fill(account.password);
  await Promise.all([
    page.waitForURL(url => !url.pathname.endsWith('/login'), { timeout: 30_000 }),
    page.keyboard.press('Enter')
  ]);
  await page.locator('#mainContent').waitFor({ state: 'visible', timeout: 60_000 });

  await settleWelcomeAfterNavigation(page);
  await page.waitForFunction(() => Boolean(window.TaxonomyRoleSurface?.ready), null, { timeout: 20_000 });
  await page.evaluate(() => window.TaxonomyRoleSurface.ready);

  return { browser, context, page, account };
}

/** The task hierarchy is attached only after localized onboarding and database guidance settle. */
export async function settleWelcomeAfterNavigation(page) {
  await page.evaluate(() => window.TaxonomyI18n?.ready?.());
  await page.locator('#analysisTaskProgress').waitFor({ state: 'attached', timeout: 20_000 });
  const onboardingDismiss = page.locator('#onboardingDismiss');
  if (await onboardingDismiss.isVisible()) {
    await onboardingDismiss.focus();
    await page.keyboard.press('Enter');
    await page.locator('#onboardingOverlay').waitFor({ state: 'detached', timeout: 5_000 });
  }
}

export async function csrfJson(page, endpoint, {
  method = 'POST',
  body = undefined
} = {}) {
  return page.evaluate(async ({ endpoint, method, body }) => {
    const token = document.querySelector('meta[name="_csrf"]')?.content;
    const header = document.querySelector('meta[name="_csrf_header"]')?.content || 'X-CSRF-TOKEN';
    const headers = { 'Content-Type': 'application/json' };
    if (token) headers[header] = token;
    const response = await fetch(endpoint, {
      method,
      headers,
      body: body === undefined ? undefined : JSON.stringify(body)
    });
    const text = await response.text();
    let json = null;
    try { json = text ? JSON.parse(text) : null; } catch { /* status and text remain evidence */ }
    return { status: response.status, text, json };
  }, { endpoint, method, body });
}

export async function openSharedNavigation(page) {
  const toggle = page.locator('#applicationNavigationMenu > summary');
  if (await toggle.isVisible().catch(() => false)) {
    const menu = page.locator('#applicationNavigationMenu');
    if (await menu.getAttribute('open') === null) await toggle.click();
  }
}

export async function waitForSharedNavigationToClose(page) {
  if (await page.locator('#applicationNavigationMenu > summary').isVisible().catch(() => false)) {
    await page.locator('#applicationNavigationMenu:not([open])').waitFor({ state: 'attached' });
  }
}

export async function navigateToPage(page, pageId) {
  const category = { help: 'Help', graph: 'Tools', admin: 'Tools', preferences: 'Tools',
    versions: 'View', 'dsl-editor': 'View' }[pageId];
  if (category) {
    await openSharedNavigation(page);
    const menu = page.locator(`#application${category}`);
    if (await menu.getAttribute('open') === null) await menu.locator(':scope > summary').click();
  }
  const selector = { analyze: '#applicationRequirementLink', architecture: '#applicationArchitectureLink',
    help: '#main-tab-help', admin: '#adminNavTab', preferences: '#preferencesNavTab' }[pageId]
    || `#applicationMenuGroups [data-page="${pageId}"]`;
  await page.locator(selector).click();
  if (category) await waitForSharedNavigationToClose(page);
  await page.locator(`#tab-${pageId}`).waitFor({ state: 'visible', timeout: 20_000 });
}

export async function navigateArchitectureSubtab(page, subtab) {
  const aliases = {
    overview: 'arch-overview',
    relations: 'arch-relations',
    export: 'arch-export'
  };
  const actualSubtab = aliases[subtab] || subtab;
  await navigateToPage(page, 'architecture');
  const control = page.locator(`#architectureSubTabs [data-subtab="${actualSubtab}"]`);
  await control.scrollIntoViewIfNeeded();
  await control.click();
  await page.locator(`#subtab-${actualSubtab}`).waitFor({ state: 'visible', timeout: 20_000 });
}
