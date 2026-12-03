import { createRequire } from 'node:module';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const require = createRequire(import.meta.url);
const { registry: { Registry, registry: standardRegistry } } = require('playwright-core/lib/coreBundle');
const packageRoot = path.dirname(require.resolve('playwright-core/package.json'));
const installedManifest = require(path.join(packageRoot, 'browsers.json'));

// Firefox 159 / r1572 crashes when axe and Playwright read ARIA reflection in
// different JavaScript worlds (Mozilla 2090055, Playwright 44135).
// Official Firefox 159 / r1575 fixes the native cache without changing our
// stable Playwright dependency or any accessibility checks:
// https://github.com/microsoft/playwright/commit/8fd981fea266ee59586ebdac76bbc0ce853cdffc
export function browserManifestWithFirefoxAriaFix(manifest) {
  const firefox = manifest.browsers.find(browser => browser.name === 'firefox');
  if (firefox?.revision !== '1572') return manifest;
  if (firefox.browserVersion !== '159.0') {
    throw new Error('Review the Firefox ARIA fix: revision 1572 must be Firefox 159.0.');
  }
  return {
    ...manifest,
    browsers: manifest.browsers.map(browser => browser === firefox
      ? { ...browser, revision: '1575' } : browser)
  };
}

const browserManifest = browserManifestWithFirefoxAriaFix(installedManifest);
const hasFirefoxOverride = browserManifest !== installedManifest;
const browserRegistry = hasFirefoxOverride ? new Registry(browserManifest) : standardRegistry;

export function browserLaunchOptions(browserName) {
  return {
    headless: true,
    ...(browserName === 'firefox' && hasFirefoxOverride
      ? { executablePath: browserRegistry.findExecutable('firefox').executablePath() } : {})
  };
}

export async function installBrowsers(browserNames, { withDeps = false } = {}) {
  const executables = browserRegistry.resolveBrowsers(browserNames, {});
  if (withDeps) await browserRegistry.installDeps(executables, false);
  // The unchanged package manifest still names r1572. Standard cache GC would
  // discard r1575, including during a Chromium-only preparation. Retain cached
  // browsers only while this specific override is needed; newer manifests use
  // the standard registry, executable path and normal cache cleanup again.
  await browserRegistry.install(executables, { gc: !hasFirefoxOverride });
  await browserRegistry.validateHostRequirementsForExecutablesIfNeeded(executables, 'javascript');
}

if (process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  const [command, ...args] = process.argv.slice(2);
  if (command !== 'install') throw new Error('Usage: playwright-browser-runtime.mjs install [--with-deps] [browser...]');
  await installBrowsers(args.filter(arg => arg !== '--with-deps'), {
    withDeps: args.includes('--with-deps')
  });
}
