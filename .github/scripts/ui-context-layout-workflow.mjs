import { expect } from '@playwright/test';
import { navigateToPage } from './ui-role-fixtures.mjs';

async function settleLayout(page) {
  await page.evaluate(() => new Promise(resolve => requestAnimationFrame(() => requestAnimationFrame(resolve))));
}

async function bounds(page, selectors) {
  return page.evaluate(selectors => Object.fromEntries(selectors.map(selector => {
    const element = document.querySelector(selector);
    if (!element) return [selector, null];
    const rect = element.getBoundingClientRect();
    return [selector, { x: rect.x, y: rect.y, width: rect.width, height: rect.height,
      right: rect.right, bottom: rect.bottom }];
  })), selectors);
}

/** Real templates, catalogue, navigation and CSS; long log content is a local QA fixture. */
export async function runMainContextLayoutWorkflow({ page, evidence }) {
  const originalViewport = page.viewportSize();
  const originalInput = await page.locator('#businessText').inputValue();
  try {
    await navigateToPage(page, 'analyze');
    await page.locator('#businessText').fill('');
    await expect(page.locator('#businessText')).toHaveValue('');
    for (const viewport of [{ width: 1366, height: 768 }, { width: 1024, height: 768 },
      { width: 390, height: 844 }]) {
      await page.setViewportSize(viewport);
      await page.evaluate(() => scrollTo(0, 0));
      await settleLayout(page);
      const geometry = await bounds(page, ['#analysisTaskProgress', '#businessText', '#copilotBtn']);
      evidence.assert(geometry['#businessText'].y + 80 < viewport.height,
        'The requirement input must have useful space in the initial viewport: ' + JSON.stringify({ viewport, geometry }));
      evidence.assert(geometry['#copilotBtn'].bottom <= viewport.height,
        'The primary action must be visible without scrolling on the empty task: ' + JSON.stringify({ viewport, geometry }));
      evidence.assert(geometry['#analysisTaskProgress'].height < 200,
        'Progress guidance must leave room for the task: ' + JSON.stringify({ viewport, geometry }));
      if (viewport.width >= 992) {
        evidence.assert(await page.locator('#searchPanel > summary').isVisible(),
          'Desktop catalogue search must be directly discoverable beside the catalogue');
      }
      await evidence.saveRequiredViewportState('qa-context-analysis-' + viewport.width, '#mainContent');
    }
    for (const viewport of [{ width: 1366, height: 768 }, { width: 1024, height: 768 }]) {
      await page.setViewportSize(viewport);
      await navigateToPage(page, 'dsl-editor');
      await settleLayout(page);
      const geometry = await bounds(page, ['#mainContent', '#dslEditorContainer', '#dslFormatBtn']);
      evidence.assert(geometry['#dslEditorContainer'].width >= geometry['#mainContent'].width * 0.6,
        'The active DSL editor must receive most of the working width: ' + JSON.stringify({ viewport, geometry }));
      evidence.assert(geometry['#dslFormatBtn'].right <= viewport.width,
        'Every DSL toolbar action must remain inside the viewport');
      evidence.assert(!(await page.locator('#leftPanel').isVisible()),
        'The separate catalogue must yield its space while editing the DSL');
      await evidence.saveRequiredViewportState('qa-context-dsl-' + viewport.width, '#tab-dsl-editor');
    }

    await page.setViewportSize({ width: 1366, height: 768 });
    await navigateToPage(page, 'analyze');
    const originalLog = await page.locator('#llmCommLogContent').innerHTML();
    try {
      await page.evaluate(() => {
        document.getElementById('analysisSecondaryTools').open = true;
        document.getElementById('llmCommLog').open = true;
        const content = document.getElementById('llmCommLogContent');
        content.replaceChildren(...Array.from({ length: 80 }, (_, index) => {
          const row = document.createElement('p');
          row.textContent = 'QA log entry ' + (index + 1);
          return row;
        }));
      });
      const geometry = await bounds(page, ['#leftPanel > .card', '#leftPanel > .card > .card-body']);
      evidence.assert(geometry['#leftPanel > .card'].bottom - geometry['#leftPanel > .card > .card-body'].bottom < 8,
        'Expanded analysis tools must not stretch an empty reference card: ' + JSON.stringify(geometry));
    } finally {
      await page.locator('#llmCommLogContent').evaluate((element, html) => { element.innerHTML = html; }, originalLog);
      await page.evaluate(() => {
        document.getElementById('analysisSecondaryTools').open = false;
        document.getElementById('llmCommLog').open = false;
      });
    }
    evidence.passed('task-first initial viewport, full-width DSL editing and independently sized catalogue at laptop and phone widths');
  } finally {
    await page.setViewportSize(originalViewport);
    await navigateToPage(page, 'analyze');
    await page.locator('#businessText').fill(originalInput);
  }
}

/** Scores are controlled QA evidence on real catalogue identities, never an LLM result. */
export async function runReviewNavigationWorkflow({ page, evidence }) {
  const original = await page.evaluate(() => ({
    input: document.getElementById('businessText').value,
    state: Object.fromEntries(['currentScores', 'currentRawScores', 'currentReasons', 'lastAnalysisScope',
      'lastAnalysisDurationMillis', 'lastAnalyzedText', 'currentView'].map(key => [key, window.TaxonomyState[key]]))
  }));
  const providerRequests = [];
  const observeRequest = request => {
    const postAnalysis = request.method() === 'POST'
      && /\/api\/(?:analyze|analyze-node|justify-leaf|analysis-sessions|copilot)(?:[/?]|$)/.test(request.url());
    // Native expansion uses GET analyze-node; EventSource uses GET analyze-stream.
    const getAnalysis = request.method() === 'GET'
      && /\/api\/analyze-(?:node|stream)(?:[/?]|$)/.test(request.url());
    if (postAnalysis || getAnalysis) providerRequests.push(request.url());
  };
  page.on('request', observeRequest);
  try {
    await page.waitForFunction(() => window.TaxonomyState.taxonomyData.length > 0);
    const selected = await page.evaluate(() => {
      const utils = window.TaxonomyUtils;
      const root = window.TaxonomyState.taxonomyData.find(node =>
        utils.isTaxonomyContainer(node) && node.children?.length);
      if (!root) throw new Error('No classified taxonomy container is available for review navigation');
      const firstEntry = utils.contentRoots([root])[0];
      if (!firstEntry || utils.isTaxonomyContainer(firstEntry)) {
        throw new Error('The selected area has no original first catalogue entry');
      }
      let leaf = firstEntry;
      while (leaf.children?.length) leaf = leaf.children[leaf.children.length - 1];
      return { root: root.code, firstEntry: firstEntry.code, leaf: leaf.code, name: leaf.name };
    });
    for (const view of ['list', 'tabs', 'tree', 'sunburst', 'decision', 'summary']) {
      const frozen = await page.evaluate(({ view, selected }) => {
        const input = document.getElementById('businessText');
        input.value = 'QA review navigation fixture';
        input.dispatchEvent(new Event('input', { bubbles: true }));
        input.classList.remove('stale-results');
        document.getElementById('statusArea').replaceChildren();
        const state = window.TaxonomyState;
        state.currentScores = { [selected.root]: 99, [selected.leaf]: 98, 'QA-NOT-IN-CATALOGUE': 100 };
        state.currentRawScores = { ...state.currentScores };
        state.currentReasons = { [selected.leaf]: 'QA rationale for the strongest catalogue match' };
        state.lastAnalyzedText = input.value;
        state.lastAnalysisDurationMillis = 12345;
        state.lastAnalysisScope = { selectedRoots: [selected.root], mode: 'TAXONOMIES_ONLY' };
        window.TaxonomyBrowse.switchView(view);
        window.TaxonomyOnboarding.syncTaskProgress();
        return JSON.stringify([state.currentScores, state.currentRawScores, state.currentReasons,
          state.lastAnalysisScope, state.lastAnalysisDurationMillis]);
      }, { view, selected });
      await expect(page.locator('#taskNextAction')).toHaveAttribute('data-action', 'review-results');
      await page.locator('#taskNextAction').click();
      await expect.poll(() => page.evaluate(() => document.activeElement?.dataset.code),
        { message: 'Review must focus the strongest known match from ' + view }).toBe(selected.leaf);
      await expect(page.locator('#taskNextAction')).toHaveAttribute('data-action', 'open-architecture');
      evidence.assert(await page.evaluate(() => {
        const state = window.TaxonomyState;
        return JSON.stringify([state.currentScores, state.currentRawScores, state.currentReasons,
          state.lastAnalysisScope, state.lastAnalysisDurationMillis]);
      }) === frozen, 'Review navigation must preserve scores, reasons, scope and measured duration');
    }
    evidence.assert(providerRequests.length === 0, 'Inspecting existing results must not start a provider request');
    evidence.passed('strongest original match wins over higher area relevance from all six views, with frozen evidence and no new analysis');

    await page.evaluate(code => {
      const input = document.getElementById('businessText');
      input.dispatchEvent(new Event('input', { bubbles: true }));
      input.classList.remove('stale-results');
      window.TaxonomyState.currentScores = { [code]: 0 };
      window.TaxonomyState.currentRawScores = { [code]: 0 };
      window.TaxonomyState.currentReasons = { [code]: 'QA rationale explaining zero relevance' };
      window.TaxonomyBrowse.switchView('sunburst');
      window.TaxonomyOnboarding.syncTaskProgress();
    }, selected.firstEntry);
    await expect(page.locator('#taskNextAction')).toHaveText('Bewertungen prüfen');
    await expect(page.locator('#taskGuidance')).toContainText('keine positive Relevanz');
    await page.locator('#taskNextAction').click();
    await expect.poll(() => page.evaluate(() => document.activeElement?.dataset.code)).toBe(selected.firstEntry);
    const zeroNode = page.locator('#taxonomyTree .tax-node[data-code="' + selected.firstEntry + '"]');
    await expect(zeroNode.locator(':scope > .tax-node-header[role="treeitem"]'))
      .toHaveAccessibleDescription(/QA rationale explaining zero relevance/);
    await expect(zeroNode.locator(':scope > .tax-node-header > .tax-reason-icon'))
      .toHaveAttribute('title', 'QA rationale explaining zero relevance');
    await expect(page.locator('#taskNextAction')).toHaveAttribute('data-action', 'open-architecture');

    for (const score of [0, 91]) {
      const frozen = await page.evaluate(({ code, score }) => {
        const input = document.getElementById('businessText');
        input.dispatchEvent(new Event('input', { bubbles: true }));
        input.classList.remove('stale-results');
        const state = window.TaxonomyState;
        state.currentScores = { [code]: score };
        state.currentRawScores = { [code]: score };
        state.currentReasons = { [code]: 'QA area relevance evidence' };
        window.TaxonomyBrowse.switchView('sunburst');
        window.TaxonomyOnboarding.syncTaskProgress();
        return JSON.stringify([state.taxonomyData, state.currentScores, state.currentRawScores,
          state.currentReasons, state.lastAnalysisScope, state.lastAnalysisDurationMillis]);
      }, { code: selected.root, score });
      const areaRelevance = await page.evaluate(score =>
        window.TaxonomyI18n.t('browse.container.relevance', score), score);
      await expect(page.locator('#taskNextAction')).toHaveText('Bewertungen prüfen');
      await expect(page.locator('#taskNextAction')).toHaveAttribute('data-action', 'review-results');
      await expect(page.locator('#taskGuidance')).toHaveText(selected.root + ' · ' + areaRelevance);
      await page.locator('#taskNextAction').click();
      const area = page.locator('#taxonomyTree .tax-container[data-taxonomy-container="' + selected.root + '"]');
      const heading = area.locator(':scope > .tax-container-heading');
      const toggle = area.locator(':scope > .tax-container-heading > button.tax-container-toggle');
      const contentTree = area.locator(':scope > .tax-children');
      await expect(page.locator('#taxonomyTree')).toHaveAttribute('role', 'region');
      await expect(area).toHaveAttribute('role', 'group');
      await expect(area).not.toHaveAttribute('aria-expanded', /./);
      await expect(toggle).toHaveAttribute('type', 'button');
      await expect(toggle).toBeFocused();
      await expect(toggle).toHaveAttribute('aria-expanded', 'true');
      await expect(contentTree).toHaveAttribute('role', 'tree');
      await expect(contentTree).toHaveAttribute('aria-labelledby', await heading.getAttribute('id'));
      await expect(contentTree.locator('.tax-container-heading')).toHaveCount(0);
      for (const tree of await page.locator('#taxonomyTree [role="tree"]:visible').all()) {
        const tabStop = tree.locator('[role="treeitem"][tabindex="0"]');
        await expect(tabStop).toHaveCount(1);
        await expect(tabStop).toBeVisible();
      }
      await expect(area.locator(':scope > .tax-container-heading > .tax-container-score')).toHaveText(areaRelevance);
      await expect(page.locator('#taxonomyTree .tax-node[data-code="' + selected.root + '"]')).toHaveCount(0);
      await expect(area.locator('.tax-node .tax-pct')).toHaveCount(0);
      await expect(page.locator('#taskNextAction')).toHaveAttribute('data-action', 'open-architecture');
      evidence.assert(await page.evaluate(() => {
        const state = window.TaxonomyState;
        return JSON.stringify([state.taxonomyData, state.currentScores, state.currentRawScores,
          state.currentReasons, state.lastAnalysisScope, state.lastAnalysisDurationMillis]);
      }) === frozen, 'Area review must preserve catalogue, scores, raw evidence, reasons, scope and duration');
      evidence.assert(providerRequests.length === 0, 'Reviewing an area assessment must not start a provider request');
    }
    evidence.passed('zero and positive area-only assessments focus the native heading with distinct area relevance and unchanged evidence');

    await page.evaluate(() => {
      document.getElementById('businessText').dispatchEvent(new Event('input', { bubbles: true }));
      document.getElementById('businessText').classList.remove('stale-results');
      window.TaxonomyState.currentScores = { 'QA-NOT-IN-CATALOGUE': 100 };
      window.TaxonomyOnboarding.syncTaskProgress();
    });
    await page.locator('#taskNextAction').click();
    await expect(page.locator('#taskGuidance')).toBeVisible();
    await expect(page.locator('#taskGuidance')).toContainText('kein bewertetes Element');
    await expect(page.locator('#taskNextAction')).toHaveAttribute('data-action', 'review-results');
    evidence.assert(providerRequests.length === 0, 'Zero and missing catalogue evidence must not trigger an analysis');
    evidence.passed('zero relevance is described honestly; unavailable catalogue evidence does not falsely advance review');

    // The same catalogue search must stay visible when invoked from architecture.
    const similarRoute = '**/api/search/similar/' + encodeURIComponent(selected.root) + '?*';
    const similarHandler = route => route.fulfill({ status: 200, contentType: 'application/json',
      body: JSON.stringify([{ code: selected.leaf, name: selected.name, score: 0.98 }]) });
    await page.route(similarRoute, similarHandler);
    try {
      await navigateToPage(page, 'architecture');
      await page.evaluate(code => window.TaxonomySearch.findSimilar(code), selected.root);
      await expect(page.locator('#searchResultsArea')).toContainText(selected.leaf);
      await expect(page.locator('#searchResultsArea')).toBeVisible();
      evidence.assert(await page.locator('#analysisSecondaryTools').evaluate(element => !element.open),
        'Catalogue search must not open unrelated analysis tools');
      evidence.passed('Find Similar reveals its results beside the catalogue from the architecture context');
    } finally {
      await page.unroute(similarRoute, similarHandler);
    }
  } finally {
    page.off('request', observeRequest);
    await navigateToPage(page, 'analyze');
    await page.evaluate(original => {
      document.getElementById('businessText').value = original.input;
      document.getElementById('businessText').dispatchEvent(new Event('input', { bubbles: true }));
      Object.assign(window.TaxonomyState, original.state);
      document.getElementById('businessText').classList.remove('stale-results');
      window.TaxonomyBrowse.switchView(original.state.currentView);
      window.TaxonomyOnboarding.syncTaskProgress();
      document.getElementById('searchPanel').open = false;
    }, original);
  }
}

/** Uses the caller's explicit snapshot fixture with real renderer and browser layout. */
export async function runWorkbenchContextLayoutWorkflow({ page, evidence }) {
  const originalViewport = page.viewportSize();
  try {
    for (const viewport of [{ width: 1920, height: 1080 }, { width: 1366, height: 768 },
      { width: 1024, height: 768 }, { width: 390, height: 844 }]) {
      await page.setViewportSize(viewport);
      await page.evaluate(() => scrollTo(0, 0));
      await settleLayout(page);
      const geometry = await bounds(page, ['.workbench-toolbar', '.workbench-grid',
        '#architectureCanvasShell', '.workbench-detail-panel']);
      const canvas = geometry['#architectureCanvasShell'];
      if (viewport.width > 900) {
        evidence.assert(canvas.bottom <= viewport.height + 1
          && geometry['.workbench-detail-panel'].bottom <= viewport.height + 1,
        'Diagram and independently scrolling details must fit the real viewport: ' + JSON.stringify({ viewport, geometry }));
        evidence.assert(canvas.height >= viewport.height * 0.5,
          'The diagram must receive at least half of the desktop viewport height: ' + JSON.stringify({ viewport, geometry }));
      } else {
        evidence.assert(canvas.y <= viewport.height * 0.7,
          'Mobile users must encounter useful diagram content before the first screen ends: ' + JSON.stringify({ viewport, geometry }));
      }
      evidence.assert(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth + 1),
        'Workbench controls must reflow without page-wide horizontal scrolling');
      await evidence.saveRequiredViewportState('qa-context-workbench-' + viewport.width, '.workbench-grid');
    }
    // The two saved elements are far apart. After Fit, both must be reachable by
    // keyboard even when their labels are too small to read in the overview.
    await page.locator('#fitArchitecture').click();
    const canvas = page.locator('#architectureCanvas');
    await expect.poll(() => canvas.evaluate(svg => {
      const frame = svg.getBoundingClientRect();
      const nodes = [...svg.querySelectorAll('[data-node-id]')];
      return nodes.length === 2 && nodes.every(node => {
        const card = node.getBoundingClientRect();
        return card.width > 0 && card.left >= frame.left - 1 && card.right <= frame.right + 1
          && card.top >= frame.top - 1 && card.bottom <= frame.bottom + 1;
      });
    })).toBe(true);
    const node = canvas.locator('[data-node-id="QA-01"]');
    const edge = canvas.locator('[data-edge-id="QA-edge"][role="button"]');
    await node.focus();
    await page.keyboard.press('Enter');
    const details = page.locator('#architectureDetails');
    await expect(details).toContainText('Original English architecture title');
    await page.locator('#architectureFocus').click();
    await expect(page.locator('#architectureFocus')).toHaveAttribute('aria-pressed', 'true');
    await edge.focus();
    await page.keyboard.press('Enter');
    await expect(details.locator('dd')).toContainText(['SUPPORTS', 'QA-01', 'QA-02']);
    const definition = label => details.locator('dt').filter({hasText: label}).locator('xpath=following-sibling::dd[1]');
    await expect(definition('Beitrag der Quelle')).toHaveText('Evaluated source function');
    await expect(definition('Beitrag des Ziels')).toHaveText('Evaluated target function');
    await expect(definition('Bedingung der Quelle')).toHaveText('Source-only condition');
    await expect(definition('Notwendigkeit')).toHaveText('Alternative');
    await expect(definition('Katalogbedingung')).toHaveText('Recorded catalogue condition');
    await expect(definition('Bedingungsstatus')).toHaveText('Erfüllt');
    await expect(details.getByText('Bedingung des Ziels', {exact: true})).toHaveCount(0);
    await expect(details.getByText('Shared original passage.', {exact: true})).toHaveCount(1);
    // Long translated labels must leave a readable column for the actual quoted evidence.
    for (const width of [1280, 768, 390]) {
      await page.setViewportSize({width, height: 844});
      await settleLayout(page);
      const columns = await details.getByText('Shared original passage.', {exact: true}).evaluate(value => {
        const frame = value.parentElement.getBoundingClientRect();
        const label = value.previousElementSibling.getBoundingClientRect();
        const field = value.getBoundingClientRect();
        return {available: frame.width, text: field.width, stacked: label.bottom <= field.top + 1,
          within: field.left >= frame.left - 1 && field.right <= frame.right + 1};
      });
      evidence.assert(columns.within && columns.text >= columns.available * .6,
        'A long evidence label must leave at least 60% of the panel for its value: ' + JSON.stringify({width, columns}));
      if (columns.available <= 390) {
        evidence.assert(columns.stacked, 'Narrow relation details must place the label above its full-width evidence');
      }
    }
    await details.getByText('Originalfassung anzeigen', {exact: true}).click();
    await expect(details.getByText('Original stored relation evidence', {exact: true})).toBeVisible();
    await details.getByText('Originalfassung anzeigen', {exact: true}).click();

    await details.scrollIntoViewIfNeeded();
    await evidence.saveRequiredViewportState('qa-context-workbench-mobile-relation', '#architectureDetails');
    await page.locator('#architectureOverview').click();
    await node.focus();
    await page.keyboard.press('Enter');
    evidence.passed('mobile Fit keeps elements and their relationship inspectable with the keyboard');

    const disclosure = page.locator('#architectureExportOptions');
    for (const width of [1024, 390, 320]) {
      await page.setViewportSize({ width, height: 844 });
      await page.evaluate(() => scrollTo(0, 0));
      const title = page.locator('#architectureWorkspaceTitle');
      evidence.assert(await title.evaluate(heading => heading.scrollWidth <= heading.clientWidth + 1),
        'The full workbench title must fit beside print and export at ' + width + 'px');
      await disclosure.locator('summary').focus();
      await page.keyboard.press('Enter');
      await expect(disclosure).toHaveAttribute('open', '');
      const menu = await bounds(page, ['.workbench-export-content']);
      evidence.assert(menu['.workbench-export-content'].x >= 0
        && menu['.workbench-export-content'].right <= width,
      'Wrapped export trigger must not push its menu offscreen: ' + JSON.stringify({ width, menu }));
      await expect(page.locator('#downloadArchitectureSvg')).toBeVisible();
      await expect(page.locator('#downloadArchitecturePdf')).toBeVisible();
      await expect(page.locator('#downloadArchitectureWord')).toBeVisible();
      await expect(page.locator('#downloadDecisionWord')).toBeVisible();
      if (width === 390) {
        await evidence.axeState('qa-context-workbench-export-options', '#architectureExportOptions');
        await evidence.saveRequiredViewportState('qa-context-workbench-mobile-exports', '#architectureExportOptions');
      }
      await page.keyboard.press('Escape');
      await expect(disclosure).not.toHaveAttribute('open', '');
      await expect(disclosure.locator('summary')).toBeFocused();
    }
    evidence.passed('workbench allocates remaining height from actual toolbar geometry; all export formats remain keyboard reachable');
  } finally {
    await page.setViewportSize(originalViewport);
  }
}
