import test from 'node:test';
import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import path from 'node:path';
import { readFile } from 'node:fs/promises';
import { browserManifestWithFirefoxAriaFix, browserLaunchOptions } from './playwright-browser-runtime.mjs';

test('only the affected Firefox revision is replaced without mutating the installed manifest', () => {
  const manifest = { browsers: [
    { name: 'chromium', revision: '1255', browserVersion: '159.0.8154.6' },
    { name: 'firefox', revision: '1572', browserVersion: '159.0', installByDefault: true },
    { name: 'webkit', revision: '2388', revisionOverrides: { 'mac14': '2251' } }
  ] };
  const original = structuredClone(manifest);
  const resolved = browserManifestWithFirefoxAriaFix(manifest);
  assert.deepEqual(manifest, original);
  assert.deepEqual(resolved.browsers, [manifest.browsers[0],
    { ...manifest.browsers[1], revision: '1575' }, manifest.browsers[2]]);
});

test('a newer fixed package manifest needs no override or browser downgrade', () => {
  const manifest = { browsers: [{ name: 'firefox', revision: '1578', browserVersion: '161.0' }] };
  assert.equal(browserManifestWithFirefoxAriaFix(manifest), manifest);
  assert.throws(() => browserManifestWithFirefoxAriaFix({ browsers: [
    { name: 'firefox', revision: '1572', browserVersion: 'unexpected' }
  ] }), /revision 1572 must be Firefox 159\.0/);
});

test('Firefox resolves its honest revision inside Playwrights configured portable cache', () => {
  const cache = path.resolve('target', 'firefox-pin-cache-contract');
  const source = `import { browserLaunchOptions } from ${JSON.stringify(new URL('./playwright-browser-runtime.mjs', import.meta.url).href)};
    console.log(JSON.stringify(browserLaunchOptions('firefox')));`;
  const result = spawnSync(process.execPath, ['--input-type=module', '-e', source], {
    encoding: 'utf8', env: { ...process.env, PLAYWRIGHT_BROWSERS_PATH: cache }
  });
  assert.equal(result.status, 0, result.stderr);
  const options = JSON.parse(result.stdout);
  assert.equal(options.headless, true);
  // This assertion follows the same installed-manifest decision as future
  // Playwright updates; only the known affected package needs an explicit path.
  if (browserLaunchOptions('firefox').executablePath) {
    assert.ok(options.executablePath.startsWith(path.join(cache, 'firefox-1575') + path.sep));
    assert.doesNotMatch(options.executablePath, /firefox-1572/);
  } else {
    assert.deepEqual(options, { headless: true });
  }
  assert.deepEqual(browserLaunchOptions('chromium'), { headless: true });
  assert.deepEqual(browserLaunchOptions('webkit'), { headless: true });
});

test('local Maven browser preparation uses the same runtime as hosted UI shards', async () => {
  const pom = await readFile(new URL('../../pom.xml', import.meta.url), 'utf8');
  const pkg = JSON.parse(await readFile(new URL('../../package.json', import.meta.url), 'utf8'));
  assert.match(pom, /<taxonomy\.playwright\.install\.arguments>run install:playwright -- --with-deps chromium firefox webkit<\//);
  assert.equal(pkg.scripts['install:playwright'],
    'node .github/scripts/playwright-browser-runtime.mjs install');
});
