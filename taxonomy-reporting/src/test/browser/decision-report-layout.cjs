#!/usr/bin/env node
/* Consumer regression for an actual exported decision report. No application server required.
 * Run with an existing Playwright installation, for example:
 * NODE_PATH=/path/to/node_modules node decision-report-layout.cjs \
 *   --html /path/to/decision-report.html --out /new/evidence/directory \
 *   --executable /path/to/chrome-headless-shell
 * The input is never modified. The output directory must not already exist.
 */
const fs = require('node:fs');
const path = require('node:path');
const crypto = require('node:crypto');
const { pathToFileURL } = require('node:url');
const { chromium } = require('playwright');

const args = Object.fromEntries(Array.from({ length: (process.argv.length - 2) / 2 },
  (_, i) => [process.argv[2 + i * 2], process.argv[3 + i * 2]]));
if (!args['--html'] || !args['--out'] || !args['--executable']) {
  throw new Error('Required: --html input.html --out NEW_DIRECTORY --executable CHROMIUM');
}
const input = path.resolve(args['--html']);
const output = path.resolve(args['--out']);
fs.mkdirSync(output);
const hash = p => crypto.createHash('sha256').update(fs.readFileSync(p)).digest('hex');
const report = { input, inputSha256Before: hash(input), executable: args['--executable'],
  startedAt: new Date().toISOString(), profiles: [], checks: [], screenshots: [], errors: [] };
const check = (name, ok, actual) => report.checks.push({ name, ok: !!ok, actual });

function contrast(foreground, background) {
  function luminance(color) {
    const channels = color.match(/[\d.]+/g).slice(0, 3).map(Number)
      .map(x => x / 255).map(x => x <= .04045 ? x / 12.92 : ((x + .055) / 1.055) ** 2.4);
    return channels[0] * .2126 + channels[1] * .7152 + channels[2] * .0722;
  }
  const a = luminance(foreground), b = luminance(background);
  return (Math.max(a, b) + .05) / (Math.min(a, b) + .05);
}

async function linkStyle(link) {
  return link.evaluate(el => {
    const style = getComputedStyle(el);
    let ancestor = el, background = 'rgba(0, 0, 0, 0)';
    while (ancestor && background === 'rgba(0, 0, 0, 0)') {
      background = getComputedStyle(ancestor).backgroundColor;
      ancestor = ancestor.parentElement;
    }
    return { color: style.color, background, decoration: style.textDecorationLine,
      outlineColor: style.outlineColor, outlineWidth: parseFloat(style.outlineWidth),
      outlineStyle: style.outlineStyle, focused: document.activeElement === el,
      focusVisible: el.matches(':focus-visible') };
  });
}

(async () => {
  let browser;
  try {
    browser = await chromium.launch({ executablePath: args['--executable'], headless: true,
      args: ['--no-sandbox', '--disable-dev-shm-usage', '--disable-background-networking'] });
    report.browserVersion = browser.version();
    for (const viewport of [{ width: 1440, height: 1000 }, { width: 390, height: 844 }]) {
      const prefix = `${viewport.width}px`;
      const context = await browser.newContext({ viewport, deviceScaleFactor: 1 });
      const page = await context.newPage();
      await page.route('http://**/*', route => route.abort());
      await page.route('https://**/*', route => route.abort());
      page.on('pageerror', error => report.errors.push(error.message));
      await page.goto(pathToFileURL(input).href, { waitUntil: 'load' });
      const layout = await page.evaluate(() => ({ viewport: innerWidth,
        documentWidth: document.documentElement.scrollWidth,
        headings: [...document.querySelectorAll('h1,h2,h3,h4,h5,h6')].map(el => {
          const rect = el.getBoundingClientRect();
          const text = document.createRange(); text.selectNodeContents(el);
          return { text: el.textContent, clientWidth: el.clientWidth, scrollWidth: el.scrollWidth,
            left: rect.left, right: rect.right,
            textOutsideViewport: [...text.getClientRects()].some(r => r.left < -1 || r.right > innerWidth + 1) };
        }) }));
      const badHeadings = layout.headings.filter(h => h.scrollWidth > h.clientWidth + 1
        || h.textOutsideViewport || h.left < -1 || h.right > viewport.width + 1);
      check(`${prefix}: document fits viewport without clipping`, layout.documentWidth <= viewport.width + 1,
        { documentWidth: layout.documentWidth, viewport: viewport.width });
      check(`${prefix}: every heading retains visible text`, !badHeadings.length, badHeadings);
      async function screenshot(name) {
        const file = path.join(output, `${prefix}-${name}.png`);
        await page.screenshot({ path: file });
        report.screenshots.push({ path: file, sha256: hash(file), viewport, name });
      }
      await screenshot('opening');
      const longest = layout.headings.reduce((a, b) => a.text.length > b.text.length ? a : b);
      await page.locator('h1,h2,h3,h4,h5,h6').filter({ hasText: longest.text }).first().scrollIntoViewIfNeeded();
      await screenshot('long-heading');
      const link = page.locator('.leading-leaf a').first();
      await link.scrollIntoViewIfNeeded();
      const normal = await linkStyle(link);
      check(`${prefix}: dark-card link text has readable contrast`, contrast(normal.color, normal.background) >= 4.5,
        { ...normal, contrast: contrast(normal.color, normal.background) });
      check(`${prefix}: dark-card link is distinguishable without color`, normal.decoration.includes('underline'), normal);
      await screenshot('summary-link');
      await link.focus();
      await page.keyboard.press('Tab');
      await page.keyboard.press('Shift+Tab');
      const focused = await linkStyle(link);
      check(`${prefix}: keyboard focus remains visibly identified`, focused.focused && focused.focusVisible
        && focused.outlineWidth >= 2 && focused.outlineStyle !== 'none'
        && contrast(focused.outlineColor, focused.background) >= 3, focused);
      check(`${prefix}: focused link retains readable contrast`, contrast(focused.color, focused.background) >= 4.5,
        { ...focused, contrast: contrast(focused.color, focused.background) });
      await screenshot('summary-keyboard-focus');
      report.profiles.push({ viewport, layout, normal, focused });
      await context.close();
    }
  } catch (error) { report.errors.push(error.stack); }
  finally {
    if (browser) await browser.close();
    report.browserClosed = true;
    report.finishedAt = new Date().toISOString();
    report.inputSha256After = hash(input);
    check('input export is unchanged', report.inputSha256Before === report.inputSha256After,
      report.inputSha256After);
    report.passed = report.errors.length === 0 && report.checks.every(c => c.ok);
    fs.writeFileSync(path.join(output, 'result.json'), JSON.stringify(report, null, 2));
    console.log(JSON.stringify({ passed: report.passed, failed: report.checks.filter(c => !c.ok),
      errors: report.errors, browserClosed: report.browserClosed, output }));
    process.exitCode = report.passed ? 0 : 1;
  }
})();
