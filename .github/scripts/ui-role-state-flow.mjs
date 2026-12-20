import {
  csrfJson,
  navigateArchitectureSubtab,
  navigateToPage,
  openSharedNavigation,
  waitForSharedNavigationToClose
} from './ui-role-fixtures.mjs';
import { createRejectedAnalysisFixture } from './ui-rejected-analysis-fixture.mjs';
import { assertControlsUnobscured } from './ui-primary-session-workflow.mjs';

function assert(condition, message) {
  if (!condition) throw new Error(message);
}

export async function createReviewCandidate(page, role, submit = csrfJson) {
  const rationalePrefix = `Role acceptance ${Date.now().toString(36)}`;
  if (role === 'USER') {
    return submit(page, '/api/proposals/from-hypothesis', {
      body: { sourceCode: 'BP', targetCode: 'BR', relationType: 'RELATED_TO',
        confidence: 0.72, rationale: rationalePrefix }
    });
  }

  const codes = await page.locator('#taxonomyTree .tax-node[data-code]').evaluateAll(nodes =>
    [...new Set(nodes.map(node => node.dataset.code).filter(Boolean))].slice(0, 14));
  // RELATED_TO is the metamodel's unrestricted relation. On a duplicate,
  // move to another real pair instead of guessing a restricted relation type.
  const relationType = 'RELATED_TO';
  let lastConflict = null;
  for (let sourceIndex = 0; sourceIndex < codes.length; sourceIndex += 1) {
    for (let targetIndex = sourceIndex + 1; targetIndex < codes.length; targetIndex += 1) {
      const rationale = `${rationalePrefix} ${sourceIndex}-${targetIndex}-${relationType}`;
      const response = await submit(page, '/api/proposals/from-hypothesis', {
        body: {
          sourceCode: codes[sourceIndex], targetCode: codes[targetIndex], relationType,
          confidence: 0.72, rationale
        }
      });
      if (response.status === 200) return { ...response, rationale };
      if (response.status === 409) {
        lastConflict = response;
        continue;
      }
      return response;
    }
  }
  return lastConflict || { status: 409, json: null, text: 'No unique proposal candidate' };
}

async function measureArchitectTask(page, proposal) {
  const startedAt = Date.now();
  await navigateArchitectureSubtab(page, 'relations');
  const pendingFilter = page.locator('#filterPending');
  await pendingFilter.waitFor({ state: 'visible', timeout: 20_000 });
  await pendingFilter.click();
  await page.waitForFunction(() => {
    const container = document.getElementById('proposalsTableContainer');
    return container && !/Loading proposals|Loading…/i.test(container.textContent || '');
  }, null, { timeout: 20_000 });

  const primarySurface = await page.evaluate(() => {
    const table = document.getElementById('proposalsTableContainer');
    const filter = document.getElementById('filterPending');
    const rect = filter?.getBoundingClientRect();
    return {
      tableVisible: Boolean(table && table.getClientRects().length),
      primaryVisible: Boolean(rect && rect.width > 0 && rect.height > 0),
      primaryFocusable: Boolean(filter && !filter.disabled && filter.tabIndex >= 0),
      primaryInsideViewport: Boolean(rect && rect.top >= 0 && rect.bottom <= window.innerHeight),
      preTaskPixels: Math.max(0, Math.round(
        document.getElementById('proposalsPanel')?.getBoundingClientRect().top || 0)),
      viewportHeight: window.innerHeight
    };
  });
  assert(primarySurface.tableVisible && primarySurface.primaryVisible
    && primarySurface.primaryFocusable,
  'ARCHITECT proposal decision surface is not visible and keyboard reachable');
  const timeToPrimaryActionMs = Date.now() - startedAt;

  if (proposal.status === 200 && proposal.json?.id) {
    const accept = page.getByRole('button', {
      name: `Accept proposal ${proposal.json.id}`
    });
    await accept.waitFor({ state: 'visible', timeout: 20_000 });
    const rowText = await accept.locator('xpath=ancestor::tr').textContent();
    assert(rowText?.includes(proposal.rationale || 'Role acceptance'),
      'Proposal review row does not expose its rationale');
    await accept.click();
    await page.waitForFunction(id =>
      !document.querySelector(`[aria-label="Accept proposal ${id}"]`),
    proposal.json.id, { timeout: 20_000 });
  } else {
    assert(proposal.status === 409,
      `ARCHITECT proposal creation returned ${proposal.status}, expected 200 or 409`);
    await page.locator('#filterAll').click();
    await page.waitForFunction(() => {
      const container = document.getElementById('proposalsTableContainer');
      return container && !/Loading proposals|Loading…/i.test(container.textContent || '');
    }, null, { timeout: 20_000 });
  }

  const originContext = await page.evaluate(() => ({
    branch: window.TaxonomyContextBar.getCurrentContext()?.branch,
    commitId: window.TaxonomyContextBar.getCurrentContext()?.commitId ?? null,
    repositoryId: window.TaxonomyArchitectureWorkflow.getScope().repositoryId,
    workspaceId: window.__TaxonomyAnalysisSessionContext.runtime.workspaceId
  }));
  assert(originContext.branch && originContext.repositoryId && originContext.workspaceId,
    'Variant task requires a confirmed original repository, workspace and branch');

  const variantName = `qa-variant-${Date.now().toString(36)}-${Math.random()
    .toString(36).slice(2, 7)}`;
  await page.evaluate(() => window.TaxonomyContextBar.showVariantDialog());
  const variantInput = page.locator('#variantNameInput');
  await variantInput.waitFor({ state: 'visible', timeout: 10_000 });
  await variantInput.fill(variantName);
  const variantEndpoint = new URL(await page.evaluate(() =>
    window.TaxonomyI18n.resolveUrl('/api/context/variant')), page.url());
  const [creationReceipt] = await Promise.all([
    page.waitForResponse(response => {
      const url = new URL(response.url());
      return response.request().method() === 'POST' && url.origin === variantEndpoint.origin
        && url.pathname === variantEndpoint.pathname && url.searchParams.get('name') === variantName;
    }),
    page.locator('#createVariantModal .btn-success').click()
  ]);
  assert(creationReceipt.status() === 200, `Creating QA variant returned ${creationReceipt.status()}`);
  await page.locator('#createVariantModal').waitFor({ state: 'hidden', timeout: 20_000 });
  const {branch: createdBranch, context: currentContext} = await creationReceipt.json();
  assert(createdBranch === variantName && currentContext?.branch === variantName,
    `Variant creation did not acknowledge ${variantName}`);
  assert(currentContext.contextId && currentContext.originBranch === originContext.branch
    && (currentContext.originCommitId ?? null) === originContext.commitId,
  'QA variant did not retain the original branch and commit');
  // The modal closes before its context refresh publishes the new variant to the browser.
  await page.waitForFunction(({ contextId, branch }) => {
    const current = window.TaxonomyContextBar.getCurrentContext();
    return current?.contextId === contextId && current.branch === branch;
  }, { contextId: currentContext.contextId, branch: currentContext.branch }, { timeout: 20_000 });
  const observedVariant = await page.evaluate(() => window.TaxonomyContextApi.current());
  assert(observedVariant?.contextId === currentContext.contextId && observedVariant.branch === currentContext.branch
    && (observedVariant.commitId ?? null) === (currentContext.commitId ?? null),
  'The current tab did not retain the context acknowledged by variant creation');
  const pageOrigin = new URL(page.url()).origin;
  const returnPath = new URL(await page.evaluate(() =>
    window.TaxonomyI18n.resolveUrl('/api/context/return-to-origin')), pageOrigin).pathname;
  const [receipt, browserContext] = await Promise.all([
    page.waitForResponse(response => {
      const url = new URL(response.url());
      return response.request().method() === 'POST' && url.origin === pageOrigin && url.pathname === returnPath;
    }),
    page.evaluate(async ({original, variant}) => {
      const bar = window.TaxonomyContextBar;
      const visible = bar.getCurrentContext();
      if (window.TaxonomyArchitectureWorkflow.getScope().repositoryId !== original.repositoryId
        || window.__TaxonomyAnalysisSessionContext.runtime.workspaceId !== original.workspaceId
        || visible?.contextId !== variant.contextId || visible.branch !== variant.branch
        || (visible.commitId ?? null) !== (variant.commitId ?? null)) {
        throw new Error('Variant return did not confirm the original repository, workspace and selected variant before dispatch');
      }
      const returned = await bar.returnToOrigin();
      if (!returned) throw new Error('Variant return did not acknowledge the selected source');
      return { returned, visible: bar.getCurrentContext() };
    }, {original: originContext, variant: currentContext})
  ]);
  assert(receipt.status() === 200, `Return from QA variant returned ${receipt.status()}`);
  const origin = await receipt.json();
  assert(origin.contextId && origin.contextId !== currentContext.contextId
    && origin.branch === originContext.branch
    && (origin.commitId ?? null) === originContext.commitId,
  'Return from QA variant did not acknowledge its original branch and commit');
  assert([browserContext.returned, browserContext.visible].every(context =>
    context?.contextId === origin.contextId && context.branch === origin.branch
      && (context.commitId ?? null) === (origin.commitId ?? null)),
  'Browser did not accept the exact context acknowledged by the return from the QA variant');
  await page.evaluate(async ({original, acknowledged}) => {
    function ownsOrigin() {
      const current = window.TaxonomyContextBar.getCurrentContext();
      const scope = window.TaxonomyArchitectureWorkflow.getScope();
      return current?.contextId === acknowledged.contextId && current.branch === original.branch
        && (current.commitId ?? null) === original.commitId
        && scope.repositoryId === original.repositoryId
        && window.__TaxonomyAnalysisSessionContext.runtime.workspaceId === original.workspaceId;
    }
    if (!ownsOrigin()) throw new Error('Variant return did not confirm the original repository, workspace and branch');
    const observed = await window.__TaxonomyAnalysisSessionContext.retryServerState();
    if (!ownsOrigin() || !observed || !window.TaxonomyAnalysisSession.state().ready) {
      throw new Error('Original analysis draft still requires confirmation after variant return');
    }
  }, {original: originContext, acknowledged: origin});

  return {
    id: 'architect-review-and-variant',
    role: 'ARCHITECT',
    taskCompleted: true,
    failedStep: null,
    timeToPrimaryActionMs,
    timeToTaskCompletionMs: Date.now() - startedAt,
    preTaskViewportPixels: primarySurface.preTaskPixels,
    preTaskViewportRatio: Number((primarySurface.preTaskPixels
      / primarySurface.viewportHeight).toFixed(4)),
    pageTransitionsBeforePrimaryAction: 1,
    navigationErrors: 0,
    primaryActionInsideInitialViewport: primarySurface.primaryInsideViewport,
    nextActionInsideInitialViewport: true,
    proposalDecisionExercised: proposal.status === 200,
    variantCreatedAndReturned: true
  };
}

async function measureAdminTask(page) {
  const startedAt = Date.now();
  await navigateToPage(page, 'admin');
  const healthPanel = page.locator('#healthDashboard');
  const summary = healthPanel.locator(':scope > summary');
  await summary.waitFor({ state: 'visible', timeout: 20_000 });
  const primary = await summary.evaluate(element => {
    const rect = element.getBoundingClientRect();
    return {
      insideViewport: rect.top >= 0 && rect.bottom <= window.innerHeight,
      top: Math.max(0, Math.round(rect.top)),
      viewportHeight: window.innerHeight,
      focusable: element.tabIndex >= 0
    };
  });
  assert(primary.focusable, 'ADMIN health summary is not keyboard focusable');
  const timeToPrimaryActionMs = Date.now() - startedAt;
  await summary.click();
  await page.waitForFunction(() => {
    const ids = ['healthOverallBadge', 'healthAiBadge', 'healthEmbeddingBadge',
      'healthMemoryBadge'];
    return ids.every(id => {
      const value = document.getElementById(id)?.textContent?.trim() || '';
      return value && !value.includes('⏳');
    });
  }, null, { timeout: 20_000 });
  const statuses = await page.evaluate(() => Object.fromEntries([
    ['overall', document.getElementById('healthOverallBadge')?.textContent?.trim() || ''],
    ['ai', document.getElementById('healthAiBadge')?.textContent?.trim() || ''],
    ['embedding', document.getElementById('healthEmbeddingBadge')?.textContent?.trim() || ''],
    ['memory', document.getElementById('healthMemoryBadge')?.textContent?.trim() || '']
  ]));
  assert(Object.values(statuses).every(Boolean),
    `ADMIN health task returned incomplete component states: ${JSON.stringify(statuses)}`);
  await Promise.all([
    page.waitForResponse(response =>
      new URL(response.url()).pathname === '/api/admin/health-summary'
        && response.status() === 200,
    { timeout: 20_000 }),
    page.locator('#healthRefreshBtn').click()
  ]);

  return {
    id: 'admin-diagnose-availability',
    role: 'ADMIN',
    taskCompleted: true,
    failedStep: null,
    timeToPrimaryActionMs,
    timeToTaskCompletionMs: Date.now() - startedAt,
    preTaskViewportPixels: primary.top,
    preTaskViewportRatio: Number((primary.top / primary.viewportHeight).toFixed(4)),
    pageTransitionsBeforePrimaryAction: 1,
    navigationErrors: 0,
    primaryActionInsideInitialViewport: primary.insideViewport,
    nextActionInsideInitialViewport: await page.locator('#healthRefreshBtn').evaluate(element => {
      const rect = element.getBoundingClientRect();
      return Boolean(rect && rect.top >= 0 && rect.bottom <= window.innerHeight);
    }),
    componentStates: statuses
  };
}

export async function runRoleStateFlow({
  page, role, zoom, forcedColors, checks, httpFailures,
  externalRequests, consoleErrors, evidence
}) {
  const passed = name => checks.push(name);
  const { runAxe, saveState } = evidence;
  const taskStartedAt = Date.now();
  const taskMeasurements = {
    schemaVersion: 1,
    roleTask: 'analyze a requirement',
    taskCompleted: false,
    failedStep: null,
    timeToPrimaryActionMs: null,
    timeToTaskCompletionMs: null,
    preTaskViewportPixels: null,
    preTaskViewportRatio: null,
    pageTransitionsBeforePrimaryAction: 1,
    navigationErrors: 0,
    primaryActionInsideInitialViewport: false,
    nextActionInsideInitialViewport: false,
    operationalContextCollapsedByDefault: false,
    secondaryToolsCollapsedByDefault: false,
    tasks: []
  };

  const settingsMenu = page.locator('#applicationTools');
  const settingsLauncher = page.locator('#applicationTools > summary');
  const adminLink = page.locator('#adminNavTab');
  const preferencesLink = page.locator('#preferencesNavTab');
  await openSharedNavigation(page);
  if (role === 'ADMIN') {
    if (await settingsMenu.getAttribute('open') === null) await settingsLauncher.click();
    await adminLink.waitFor({ state: 'visible', timeout: 20_000 });
    assert(await adminLink.isVisible(),
      'ADMIN cannot discover Administration in Tools after role authorization');
    await adminLink.click();
    await waitForSharedNavigationToClose(page);
    await page.locator('#tab-admin').waitFor({ state: 'visible', timeout: 20_000 });
    await openSharedNavigation(page);
    if (await settingsMenu.getAttribute('open') === null) await settingsLauncher.click();
    await preferencesLink.waitFor({ state: 'visible', timeout: 20_000 });
    assert(await preferencesLink.isVisible(),
      'ADMIN cannot discover Preferences in Tools after role authorization');
    await preferencesLink.click();
    await waitForSharedNavigationToClose(page);
    await page.locator('#tab-preferences').waitFor({ state: 'visible', timeout: 20_000 });
    passed('admin Tools navigation');
  } else {
    if (await settingsMenu.getAttribute('open') === null) await settingsLauncher.click();
    assert(!(await adminLink.isVisible().catch(() => false))
      && !(await preferencesLink.isVisible().catch(() => false)),
    `${role} must not see Administration or Preferences in Tools`);
    const userManagementLink = page.locator('#userManagementMenuAction');
    assert(!(await userManagementLink.isVisible().catch(() => false)),
      `${role} must not see user management in Tools`);
    passed('role-specific Tools denial');
    await settingsLauncher.click();
  }

  await navigateToPage(page, 'analyze');
  await page.locator('#taxonomyTree [role="treeitem"]').first()
    .waitFor({ state: 'visible', timeout: 90_000 });
  await page.waitForFunction(() =>
    window.TaxonomyAnalysisSession?.state?.().ready === true,
  null, { timeout: 20_000 });

  const taskSurface = await page.evaluate(() => {
    const progress = document.getElementById('analysisTaskProgress');
    const primary = document.getElementById('analyzeBtn');
    const operations = document.getElementById('operationalContextDetails');
    const secondary = document.getElementById('analysisSecondaryTools');
    const progressRect = progress?.getBoundingClientRect();
    const primaryRect = primary?.getBoundingClientRect();
    const navigation = document.querySelector('#applicationWorkspaces');
    const navigationRect = navigation?.getBoundingClientRect();
    const authorizedPages = [...new Set(Array.from(document.querySelectorAll(
      '#applicationWorkspaces [data-page], #applicationView [data-page], #applicationTools [data-page="graph"]'))
      .map(link => link.dataset.page))].sort();
    const primaryRoutes = Array.from(navigation?.querySelectorAll('[data-app-route]') || [])
      .map(link => link.dataset.appRoute);
    const focusable = Boolean(primary && !primary.disabled
      && primary.tabIndex >= 0 && getComputedStyle(primary).visibility !== 'hidden');
    return {
      progressVisible: Boolean(progressRect && progressRect.width > 0 && progressRect.height > 0),
      progressTop: progressRect?.top ?? Number.POSITIVE_INFINITY,
      viewportHeight: window.innerHeight,
      viewportWidth: window.innerWidth,
      navigationVisible: Boolean(navigationRect
        && navigationRect.width > 0 && navigationRect.height > 0),
      navigationInsideViewport: Boolean(navigationRect
        && navigationRect.top >= 0 && navigationRect.bottom <= window.innerHeight),
      taskReachable: Boolean((progressRect && progressRect.top < window.innerHeight)
        || (primaryRect && primaryRect.top >= 0 && primaryRect.bottom <= window.innerHeight)),
      authorizedPages,
      primaryRoutes,
      primaryVisible: Boolean(primaryRect && primaryRect.width > 0 && primaryRect.height > 0),
      primaryEnabled: Boolean(primary && !primary.disabled),
      primaryFocusable: focusable,
      primaryInsideViewport: Boolean(primaryRect && primaryRect.top >= 0
        && primaryRect.bottom <= window.innerHeight),
      currentStage: progress?.querySelector('[aria-current="step"]')?.id || '',
      operationalCollapsed: Boolean(operations && !operations.open),
      operationalContainsOriginalSurfaces: Boolean(operations
        && operations.contains(document.getElementById('gitStatusBar'))
        && operations.contains(document.getElementById('contextBar'))),
      secondaryCollapsed: Boolean(secondary && !secondary.open),
      secondaryContainsExpertTools: Boolean(secondary
        && secondary.contains(document.getElementById('gapAnalysisPanel'))
        && secondary.contains(document.getElementById('llmCommLog'))),
      searchBesideCatalogue: Boolean(document.getElementById('leftPanel')
        ?.contains(document.getElementById('searchPanel'))
        && !secondary?.contains(document.getElementById('searchPanel')))
    };
  });
  assert(taskSurface.progressVisible, 'Explicit analysis task progression is not visible');
  assert(taskSurface.currentStage === 'taskStageDescribe',
    `Initial analysis stage was ${taskSurface.currentStage}, expected describe`);
  assert(taskSurface.primaryVisible && taskSurface.primaryEnabled && taskSurface.primaryFocusable,
    'Primary Analyze action is not visible, enabled and focusable');
  if (taskSurface.viewportWidth < 992) {
    assert(taskSurface.navigationVisible && taskSurface.navigationInsideViewport,
      `Work-area navigation is not discoverable before any automatic scroll: ${JSON.stringify(taskSurface)}`);
    assert(taskSurface.taskReachable,
      'Neither task progression nor the primary action is initially reachable');
    assert(JSON.stringify(taskSurface.primaryRoutes)
      === JSON.stringify(['projects', 'analysis', 'architecture'])
      && JSON.stringify(taskSurface.authorizedPages)
      === JSON.stringify(['analyze', 'architecture', 'dsl-editor', 'graph', 'versions']),
    `Shared navigation lost a primary destination: ${JSON.stringify(taskSurface)}`);
    assert(taskSurface.progressTop <= taskSurface.viewportHeight
      || taskSurface.primaryInsideViewport,
    `Neither task progression nor the primary action is initially reachable: `
      + `${JSON.stringify(taskSurface)}`);
  }
  assert(taskSurface.operationalCollapsed && taskSurface.operationalContainsOriginalSurfaces,
    'Operational status must be collapsed by default while retaining original detail surfaces');
  assert(taskSurface.secondaryCollapsed && taskSurface.secondaryContainsExpertTools,
    'Secondary analysis tools must be collapsed by default and remain available');
  assert(taskSurface.searchBesideCatalogue,
    'Catalogue search must be discoverable beside its results, outside secondary analysis tools');
  taskMeasurements.timeToPrimaryActionMs = Date.now() - taskStartedAt;
  taskMeasurements.preTaskViewportPixels = Math.max(0, Math.round(taskSurface.progressTop));
  taskMeasurements.preTaskViewportRatio = Number((Math.max(0, taskSurface.progressTop)
    / taskSurface.viewportHeight).toFixed(4));
  taskMeasurements.primaryActionInsideInitialViewport = taskSurface.primaryInsideViewport;
  taskMeasurements.operationalContextCollapsedByDefault = taskSurface.operationalCollapsed;
  taskMeasurements.secondaryToolsCollapsedByDefault = taskSurface.secondaryCollapsed;
  passed('measured primary task visibility and progressive disclosure');

  const interactive = page.locator('#interactiveMode');
  if (await interactive.isChecked()) await interactive.uncheck();
  const executionMode = page.locator('#analysisExecutionMode');
  const defaultExecutionMode = await executionMode.evaluate(select =>
    [...select.options].find(option => option.defaultSelected)?.value || select.options[0]?.value);
  assert(defaultExecutionMode === 'TARGETED',
    'The ordinary requirement workflow must exercise the targeted default');
  // Independent scenarios share a server account. An empty draft can still retain
  // an earlier workflow's explicit method, so restore the declared form default.
  await executionMode.selectOption(defaultExecutionMode);
  await page.locator('#businessText').fill(
    'Provide resilient hospital communications with traceable architecture decisions.');
  await page.waitForFunction(() =>
    document.querySelector('#taskStageAnalyze[data-state="current"]'));
  passed('requirement entry advances explicit task stage');

  await page.evaluate(() => {
    window.__taxonomyQaAnalysisStatusObserver?.disconnect();
    const status = document.getElementById('statusArea');
    if (!status) throw new Error('Missing #statusArea');
    const events = [];
    window.__taxonomyQaAnalysisStatusEvents = events;
    const observer = new MutationObserver(mutations => {
      const mutationText = mutations.flatMap(mutation => {
        if (mutation.type === 'characterData') return [mutation.target.data || ''];
        return Array.from(mutation.addedNodes || [], node => node.textContent || '');
      }).join(' ').trim();
      const currentText = status.textContent?.trim() || '';
      const visible = getComputedStyle(status).display !== 'none'
        && getComputedStyle(status).visibility !== 'hidden'
        && status.getClientRects().length > 0;
      if (mutationText || currentText || visible) {
        events.push({ mutationText, currentText, visible });
      }
    });
    observer.observe(status, {
      attributes: true, childList: true, subtree: true, characterData: true
    });
    window.__taxonomyQaAnalysisStatusObserver = observer;
  });
  // Keep the real targeted request pending long enough to inspect its start
  // layout. Compact, zoomed and forced-colors profiles have separate reflow checks.
  const inspectTargetedStart = zoom === 1 && !forcedColors
    && await page.evaluate(() => innerWidth >= 1200 && innerHeight >= 768);
  const targetedRequest = inspectTargetedStart ? page.waitForRequest(request =>
    new URL(request.url()).pathname.endsWith('/api/analyze')
      && request.method() === 'POST', {timeout: 30_000}) : null;
  if (inspectTargetedStart) {
    await page.route(url => url.pathname.endsWith('/api/analyze'), async route => {
      await new Promise(resolve => setTimeout(resolve, 3_000));
      await route.continue();
    }, {times: 1});
  }
  const analysisResponse = page.waitForResponse(response =>
    new URL(response.url()).pathname.endsWith('/api/analyze')
      && response.request().method() === 'POST', {timeout: 120_000});
  const previewResponse = page.waitForResponse(response =>
    new URL(response.url()).pathname.endsWith('/api/analysis/preview')
      && response.request().method() === 'POST', {timeout: 30_000});
  await page.locator('#analyzeBtn').focus();
  await page.keyboard.press('Enter');
  if (inspectTargetedStart) {
    assert((await targetedRequest).postDataJSON().candidateReview === true,
      'The running-layout check must observe an actual targeted analysis request');
    await page.waitForFunction(() => {
      const spinner = document.getElementById('analyzeSpinner');
      const cancel = document.getElementById('cancelAnalysisBtn');
      return document.getElementById('analyzeBtn')?.disabled
        && spinner && !spinner.classList.contains('d-none')
        && cancel?.getClientRects().length > 0;
    }, null, {timeout: 10_000});
    await page.evaluate(() => new Promise(resolve =>
      requestAnimationFrame(() => requestAnimationFrame(resolve))));
    // Do not repair scroll or focus here: losing these controls during startup is a regression.
    await assertControlsUnobscured(page,
      ['#providerSelect', '#copilotBtn', '#analyzeBtn', '#cancelAnalysisBtn'],
      'running targeted desktop analysis', assert);
    await saveState('analysis-targeted-running');
    passed('targeted startup retains visible, unobscured desktop controls');
  }
  const [response, preview] = await Promise.all([analysisResponse, previewResponse]);
  assert(response.ok(), `Targeted analysis failed with HTTP ${response.status()}`);
  assert(preview.ok(), `Targeted preview failed with HTTP ${preview.status()}`);
  const previewSource = await preview.json();
  const request = response.request().postDataJSON();
  assert(request.candidateReview === true && typeof request.expectedCatalogueRevision === 'string'
    && request.expectedCatalogueRevision.length > 0
    && request.expectedCatalogueRevision === previewSource.catalogueRevision
    && (request.expectedCommit ?? null) === (previewSource.commit ?? null)
    && (request.expectedSemanticRevision ?? null) === (previewSource.semanticRevision ?? null),
  `Targeted analysis lost its preview source binding: ${JSON.stringify(request)}`);
  const result = await response.json();
  const report = result.relationSearchReport || result.architectureView?.relationSearchReport;
  assert(result.status === 'SUCCESS' && Number.isInteger(result.candidateCohortSize)
    && result.candidateCohortSize > 0 && report?.sources?.length > 0
    && typeof report.originalSha256 === 'string' && report.originalSha256.length > 0
    && report.sources.length <= result.candidateCohortSize,
  'Targeted analysis did not complete with retained source assessments');
  assert(Object.keys(result.scores || {}).length === 0,
    'Candidate review must preserve qualitative evidence without manufacturing relevance scores');
  // Completion requires the accepted source report, its visible evidence and the
  // task hierarchy to agree. Numerical score badges belong to the exhaustive workflow.
  await page.waitForFunction(({sourceHash, reviewed}) => {
    const state = window.TaxonomyState;
    const evidence = state?.currentRelationSearchReport;
    const reportPanel = document.getElementById('relationSearchReportPanel');
    const reviewStage = document.querySelector('#taskStageReview[data-state="current"]');
    const nextAction = document.getElementById('taskNextAction');
    return state?.lastAnalysisStatus === 'SUCCESS'
      && evidence?.originalSha256 === sourceHash && evidence?.sources?.length === reviewed
      && reportPanel && !reportPanel.hidden && reportPanel.textContent.trim()
      && reviewStage
      && nextAction?.dataset.action === 'review-results'
      && !nextAction.disabled;
  }, {sourceHash: report.originalSha256, reviewed: report.sources.length}, { timeout: 120_000 });
  const acceptedStatus = await page.locator('#statusArea').innerText();
  assert(/candidate review complete/i.test(acceptedStatus) && !/API key|0 matches/i.test(acceptedStatus),
    `Successful candidate evidence was misreported: ${acceptedStatus}`);
  const statusEvents = await page.evaluate(() => {
    window.__taxonomyQaAnalysisStatusObserver?.disconnect();
    return window.__taxonomyQaAnalysisStatusEvents || [];
  });
  assert(statusEvents.length > 0,
    'Analysis completed without a perceivable status transition');
  const completedTaskState = await page.evaluate(() => {
    const nextAction = document.getElementById('taskNextAction');
    const rect = nextAction?.getBoundingClientRect();
    return {
      currentStage: document.querySelector('#analysisTaskProgress [aria-current="step"]')?.id || '',
      nextActionVisible: Boolean(rect && rect.width > 0 && rect.height > 0),
      nextActionInsideViewport: Boolean(rect && rect.top >= 0 && rect.bottom <= window.innerHeight),
      nextActionText: nextAction?.textContent?.trim() || '',
      viewportWidth: window.innerWidth,
      rightTop: document.getElementById('rightPanel')?.getBoundingClientRect().top
        ?? Number.POSITIVE_INFINITY,
      leftTop: document.getElementById('leftPanel')?.getBoundingClientRect().top
        ?? Number.POSITIVE_INFINITY
    };
  });
  assert(completedTaskState.currentStage === 'taskStageReview',
    `Completed analysis stage was ${completedTaskState.currentStage}, expected review`);
  assert(completedTaskState.nextActionVisible && completedTaskState.nextActionText,
    'Completed analysis has no visible contextual next action');
  taskMeasurements.taskCompleted = true;
  taskMeasurements.timeToTaskCompletionMs = Date.now() - taskStartedAt;
  taskMeasurements.nextActionInsideInitialViewport = completedTaskState.nextActionInsideViewport;
  taskMeasurements.tasks.push({
    id: 'user-analyze-requirement',
    role,
    taskCompleted: true,
    failedStep: null,
    timeToPrimaryActionMs: taskMeasurements.timeToPrimaryActionMs,
    timeToTaskCompletionMs: taskMeasurements.timeToTaskCompletionMs,
    preTaskViewportPixels: taskMeasurements.preTaskViewportPixels,
    preTaskViewportRatio: taskMeasurements.preTaskViewportRatio,
    pageTransitionsBeforePrimaryAction: 1,
    navigationErrors: 0,
    primaryActionInsideInitialViewport: taskMeasurements.primaryActionInsideInitialViewport,
    nextActionInsideInitialViewport: taskMeasurements.nextActionInsideInitialViewport
  });
  if (completedTaskState.viewportWidth < 992) {
    assert(completedTaskState.rightTop <= completedTaskState.leftTop,
      'Mobile result task appears after the reference taxonomy browser');
    taskMeasurements.tasks.push({
      id: 'mobile-read-existing-result',
      role,
      taskCompleted: true,
      failedStep: null,
      timeToPrimaryActionMs: taskMeasurements.timeToTaskCompletionMs,
      timeToTaskCompletionMs: taskMeasurements.timeToTaskCompletionMs,
      preTaskViewportPixels: taskMeasurements.preTaskViewportPixels,
      preTaskViewportRatio: taskMeasurements.preTaskViewportRatio,
      pageTransitionsBeforePrimaryAction: 0,
      navigationErrors: 0,
      primaryActionInsideInitialViewport: completedTaskState.nextActionInsideViewport,
      nextActionInsideInitialViewport: completedTaskState.nextActionInsideViewport,
      resultPrecedesReferenceTree: true
    });
  }
  passed('analysis loading, success and contextual next action');
  const architectureContrast = await page.evaluate(() => {
    const surfaceTokens = [
      '--taxonomy-layer-cap-surface',
      '--taxonomy-layer-proc-surface',
      '--taxonomy-layer-svc-surface',
      '--taxonomy-layer-app-surface',
      '--taxonomy-layer-info-surface',
      '--taxonomy-layer-comm-surface',
      '--taxonomy-layer-system-surface',
      '--taxonomy-layer-component-surface',
      '--taxonomy-layer-default-surface'
    ];
    function parseColor(value) {
      const normalized = value.trim();
      const hex = normalized.match(/^#([0-9a-f]{3}|[0-9a-f]{6})$/i);
      if (hex) {
        const digits = hex[1].length === 3
          ? [...hex[1]].map(character => character + character).join('')
          : hex[1];
        return [
          Number.parseInt(digits.slice(0, 2), 16),
          Number.parseInt(digits.slice(2, 4), 16),
          Number.parseInt(digits.slice(4, 6), 16)
        ];
      }
      const rgb = normalized.match(/rgba?\(\s*(\d+)\s*[, ]\s*(\d+)\s*[, ]\s*(\d+)/i);
      return rgb ? [Number(rgb[1]), Number(rgb[2]), Number(rgb[3])] : null;
    }
    function channel(value) {
      const normalized = value / 255;
      return normalized <= 0.04045
        ? normalized / 12.92
        : Math.pow((normalized + 0.055) / 1.055, 2.4);
    }
    function luminance(value) {
      const color = parseColor(value);
      if (!color) return null;
      return 0.2126 * channel(color[0])
        + 0.7152 * channel(color[1])
        + 0.0722 * channel(color[2]);
    }
    function ratio(foreground, background) {
      const left = luminance(foreground);
      const right = luminance(background);
      if (left === null || right === null) return null;
      return (Math.max(left, right) + 0.05) / (Math.min(left, right) + 0.05);
    }
    const root = getComputedStyle(document.documentElement);
    const foreground = root.getPropertyValue('--taxonomy-layer-on-surface').trim();
    const samples = surfaceTokens.map(token => {
      const background = root.getPropertyValue(token).trim();
      return { token, foreground, background, ratio: ratio(foreground, background) };
    });
    const validRatios = samples.map(sample => sample.ratio).filter(Number.isFinite);
    return {
      sampleCount: samples.length,
      missingTokens: samples
        .filter(sample => !sample.foreground || !sample.background || !Number.isFinite(sample.ratio))
        .map(sample => sample.token),
      minimumRatio: validRatios.length ? Math.min(...validRatios) : null,
      samples
    };
  });
  assert(architectureContrast.sampleCount === 9
    && architectureContrast.missingTokens.length === 0
    && architectureContrast.minimumRatio >= 4.5,
  `Architecture layer contrast failed: ${JSON.stringify(architectureContrast)}`);
  passed('contrast-safe architecture layer tokens');
  await runAxe('analysis-success');
  await saveState('analysis-success');

  await page.locator('#taskNextAction').click();
  await page.waitForFunction(() => {
    const nextAction = document.getElementById('taskNextAction');
    return document.querySelector('#taskStageContinue[data-state="current"]')
      && nextAction?.dataset.action === 'open-architecture'
      && document.activeElement?.id === 'relationSearchReportPanel'
      && document.querySelector('#relationSearchReportPanel details.relation-search-report')?.open === true
      && !nextAction.disabled;
  });
  passed('review action advances explicit continuation stage');
  await page.locator('#businessText').fill(
    'Provide resilient hospital communications with an emergency notification capability.');
  await page.locator('#businessText.stale-results').waitFor({ state: 'visible', timeout: 10_000 });
  await page.waitForFunction(() =>
    document.querySelector('#taskStageAnalyze[data-state="current"]'));
  passed('stale-result indication returns focus to analysis stage');

  const sunburst = page.locator('#viewSunburst');
  await sunburst.scrollIntoViewIfNeeded();
  await sunburst.click();
  await page.waitForFunction(() => window.TaxonomyState.currentView === 'sunburst');
  const rejectedAnalysis = createRejectedAnalysisFixture();
  const failedStarts = [];
  const recordFailedStart = request => {
    if (new URL(request.url()).pathname.endsWith('/api/analyze') && request.method() === 'POST') {
      failedStarts.push(request.postDataJSON());
    }
  };
  page.on('request', recordFailedStart);
  await page.route(url => url.pathname.endsWith('/api/analyze'),
    route => rejectedAnalysis.rejectStart(route), { times: 1 });
  // A passive receipt read can still own the previous run after its result is
  // visible. Wait for actual admission before exercising the single failed START.
  await page.waitForFunction(() =>
    window.TaxonomyAnalysisRecovery.startPlan(true, false, true).kind === 'NEW',
    null, { timeout: 30_000 });
  await page.locator('#analyzeBtn').click();
  await page.waitForFunction(() => {
    const text = document.querySelector('#statusArea')?.textContent?.toLowerCase() || '';
    return text.includes('error') || text.includes('failed') || text.includes('503')
      || text.includes('unavailable');
  }, null, { timeout: 30_000 });
  await rejectedAnalysis.waitForObservation(page);
  assert(failedStarts.length === 1 && failedStarts[0].candidateReview === true,
    'The unavailable-provider case must retain one actual targeted START');
  const failedContinuation = failedStarts[0].continuationId;
  await page.waitForFunction(() =>
    document.querySelector('#taskStageAnalyze[data-state="current"]')
      && document.getElementById('taskNextAction')?.dataset.action === 'check-analysis-status'
      && !document.getElementById('taskNextAction')?.disabled);
  await page.locator('#taskNextAction').click();
  await page.locator('#analysisRecoveryRefresh').waitFor({state: 'visible'});
  const [rechecked] = await Promise.all([
    page.waitForResponse(response => response.request().method() === 'GET'
      && new URL(response.url()).pathname.endsWith('/api/analysis-continuations/' + failedContinuation)),
    page.locator('#analysisRecoveryRefresh').click()
  ]);
  assert(rechecked.status() === 404,
    `The explicit status check returned ${rechecked.status()} instead of the same missing receipt`);
  await rejectedAnalysis.waitForObservation(page);
  await page.waitForFunction(id => {
    const recovery = window.TaxonomyState?.recoveryContext;
    return recovery?.id === id && recovery.syncState === 'UNAVAILABLE'
      && window.TaxonomyAnalysisRecovery?.isStatusKnown() === false
      && !document.getElementById('analysisRecoveryRefresh')?.disabled
      && document.getElementById('taskNextAction')?.dataset.action === 'check-analysis-status';
  }, failedContinuation);
  assert(failedStarts.length === 1,
    'Rechecking an unconfirmed targeted run must not submit another analysis POST');
  page.off('request', recordFailedStart);
  await page.locator('#analysisRecoveryClose').click();
  passed('unconfirmed targeted admission exposes status review instead of a new start');
  passed('explicit recovery rechecks the same continuation by GET without another POST');
  await runAxe('analysis-error');
  await saveState('analysis-error');

  const proposal = await createReviewCandidate(page, role);
  if (role === 'USER') {
    assert(proposal.status === 403, `USER proposal mutation returned ${proposal.status}, expected 403`);
    passed('user proposal mutation forbidden');
  } else if (role === 'ARCHITECT') {
    assert([200, 409].includes(proposal.status),
      `ARCHITECT proposal creation returned ${proposal.status}`);
    taskMeasurements.tasks.push(await measureArchitectTask(page, proposal));
    passed('architectural proposal review and variant creation');
  } else {
    assert([200, 409].includes(proposal.status),
      `ADMIN proposal creation returned ${proposal.status}`);
    if (proposal.status === 200 && proposal.json?.id) {
      const accepted = await csrfJson(page, `/api/proposals/${proposal.json.id}/accept`, { body: {} });
      assert(accepted.status === 200, `ADMIN proposal acceptance returned ${accepted.status}`);
    }
    passed('administrator architectural mutation permission');
    taskMeasurements.tasks.push(await measureAdminTask(page));
    passed('administrator health diagnosis task');
  }
  await runAxe('role-operation-feedback');
  await saveState('role-operation-feedback');

  await navigateToPage(page, 'analyze');
  const businessText = page.locator('#businessText');
  await businessText.focus();
  await page.evaluate(() => window.TaxonomyUtils.showMessage('Accessible QA dialog', 'QA notice'));
  const dialog = page.locator('#taxonomyAccessibleDialog');
  await dialog.waitFor({ state: 'visible' });
  assert(await page.evaluate(() => document.activeElement?.id === 'taxonomyAccessibleDialogConfirm'),
    'Dialog did not move focus to its confirmation control');
  await runAxe('dialog-open');
  await saveState('dialog-open');
  await page.keyboard.press('Enter');
  await dialog.waitFor({ state: 'hidden' });
  assert(await page.evaluate(() => document.activeElement?.id === 'businessText'),
    'Dialog did not restore focus to its invoker');
  passed('dialog focus entry and restoration');

  await page.evaluate(() => {
    window.TaxonomyOnboarding.reset();
    window.TaxonomyOnboarding.init();
  });
  const onboarding = page.locator('#onboardingOverlay');
  await onboarding.waitFor({ state: 'visible', timeout: 10_000 });
  await page.waitForFunction(() => document.activeElement?.id === 'onboardingDismiss');
  const onboardingState = await onboarding.evaluate(element => ({
    tagName: element.tagName,
    open: element.open,
    role: element.getAttribute('role'),
    ariaModal: element.getAttribute('aria-modal'),
    labelledBy: element.getAttribute('aria-labelledby'),
    describedBy: element.getAttribute('aria-describedby')
  }));
  assert(onboardingState.tagName === 'DIALOG' && onboardingState.open
    && onboardingState.role === 'dialog' && onboardingState.ariaModal === 'true'
    && onboardingState.labelledBy === 'onboardingTitle'
    && onboardingState.describedBy === 'onboardingIntro',
  `Incomplete onboarding dialog semantics: ${JSON.stringify(onboardingState)}`);
  await runAxe('onboarding-open');
  await saveState('onboarding-open');
  await page.keyboard.press('Escape');
  await onboarding.waitFor({ state: 'hidden' });
  await page.waitForFunction(() => document.activeElement?.id === 'businessText');
  passed('onboarding modal semantics, Escape close and focus restoration');

  await page.evaluate(() => {
    for (const index of [1, 2]) {
      const toast = document.createElement('div');
      toast.className = 'undo-toast';
      toast.dataset.qaOverlayToast = String(index);
      const message = document.createElement('span');
      message.textContent = `QA notification ${index}`;
      const undo = document.createElement('button');
      undo.type = 'button';
      undo.className = 'undo-btn';
      undo.textContent = 'Undo';
      toast.append(message, undo);
      document.body.appendChild(toast);
    }
  });
  await page.waitForFunction(() =>
    document.querySelectorAll('#taxonomyOverlayLane > [data-qa-overlay-toast]').length === 2);
  await businessText.scrollIntoViewIfNeeded();
  await businessText.focus();
  const overlayRefreshVersion = await page.evaluate(() => {
    const lane = document.getElementById('taxonomyOverlayLane');
    const previous = Number.parseInt(lane?.dataset.refreshVersion || '0', 10);
    window.TaxonomyOnboarding.refreshOverlayLane();
    return previous;
  });
  await page.waitForFunction(previous => {
    const current = Number.parseInt(
      document.getElementById('taxonomyOverlayLane')?.dataset.refreshVersion || '0', 10);
    return current > previous;
  }, overlayRefreshVersion);
  const overlayGeometry = await page.evaluate(() => {
    const lane = document.getElementById('taxonomyOverlayLane');
    const toasts = [...lane.querySelectorAll('[data-qa-overlay-toast]')];
    const rects = toasts.map(toast => toast.getBoundingClientRect());
    const overlaps = rects.length === 2
      && rects[0].left < rects[1].right && rects[0].right > rects[1].left
      && rects[0].top < rects[1].bottom && rects[0].bottom > rects[1].top;
    const undoRect = toasts[0].querySelector('.undo-btn').getBoundingClientRect();
    return {
      position: lane.dataset.position,
      toastCount: toasts.length,
      overlaps,
      undoWidth: undoRect.width,
      undoHeight: undoRect.height,
      activeUnobscured: window.TaxonomyOnboarding.isElementUnobscured(document.activeElement)
    };
  });
  assert(overlayGeometry.toastCount === 2 && !overlayGeometry.overlaps,
    `Overlay lane collision: ${JSON.stringify(overlayGeometry)}`);
  assert(overlayGeometry.undoWidth >= 44 && overlayGeometry.undoHeight >= 44,
    `Undo touch target is too small: ${JSON.stringify(overlayGeometry)}`);
  assert(overlayGeometry.activeUnobscured,
    `Focused control is obscured by overlay lane at ${overlayGeometry.position}`);
  if (zoom === 4) {
    const before = await businessText.evaluate(input => {
      // Start with the focused requirement fully visible beside the open notification rail.
      const lane = document.getElementById('taxonomyOverlayLane');
      lane.dataset.position = 'top-start';
      input.scrollIntoView({ block: 'center', behavior: 'instant' });
      const state = { top: input.getBoundingClientRect().top, version: Number(lane.dataset.refreshVersion),
        visible: window.TaxonomyOnboarding.isElementUnobscured(input) };
      window.TaxonomyOnboarding.refreshOverlayLane();
      return state;
    });
    assert(before.visible, 'The centered requirement must be visible beside the notification rail');
    await page.waitForFunction(version =>
      Number(document.getElementById('taxonomyOverlayLane').dataset.refreshVersion) > version, before.version);
    const after = await businessText.evaluate(input => ({
      top: input.getBoundingClientRect().top,
      visible: input === document.activeElement && window.TaxonomyOnboarding.isElementUnobscured(input)
    }));
    assert(after.visible && Math.abs(after.top - before.top) <= 1,
      `Notification repositioning moved the focused requirement: ${JSON.stringify({ before, after })}`);
  }
  await runAxe('overlay-lane');
  await saveState('overlay-lane');
  await page.evaluate(() => {
    document.querySelectorAll('[data-qa-overlay-toast]').forEach(toast => toast.remove());
  });
  passed('collision-safe overlay lane and touch targets');

  const operationalWasOpen = await page.locator('#operationalContextDetails').evaluate(el => el.open);
  await page.keyboard.press('Alt+Shift+O');
  await page.waitForFunction(previous =>
    document.getElementById('operationalContextDetails')?.open !== previous,
  operationalWasOpen);
  assert(await page.evaluate(() =>
    document.activeElement === document.querySelector('#operationalContextDetails > summary')),
  'Operational-context shortcut did not move focus to the disclosure');
  await page.keyboard.press('Alt+Shift+O');
  passed('expert keyboard access to primary task and operational context');

  const overflow = await page.evaluate(() => {
    const clientWidth = document.documentElement.clientWidth;
    const scrollWidth = document.documentElement.scrollWidth;
    const overflowingElements = [...document.querySelectorAll('body *')]
      .filter(element => element.getClientRects().length)
      .map(element => {
        const bounds = element.getBoundingClientRect();
        const style = getComputedStyle(element);
        return {
          element: element.tagName.toLowerCase()
            + (element.id ? `#${element.id}` : '')
            + [...element.classList].slice(0, 3).map(name => `.${name}`).join(''),
          left: Math.round(bounds.left), right: Math.round(bounds.right),
          width: Math.round(bounds.width), clientWidth: element.clientWidth,
          scrollWidth: element.scrollWidth, overflowX: style.overflowX
        };
      })
      .filter(bounds => bounds.width > 0 && (bounds.right > clientWidth + 2
        || (bounds.overflowX === 'visible' && bounds.scrollWidth > bounds.clientWidth + 2)))
      .slice(0, 12);
    let diagnostics = null;
    if (scrollWidth > clientWidth + 2) {
      const identify = element => element.tagName.toLowerCase()
        + (element.id ? `#${element.id}` : '')
        + [...element.classList].slice(0, 3).map(name => `.${name}`).join('');
      const measure = element => {
        if (!element) return null;
        const bounds = element.getBoundingClientRect();
        const style = getComputedStyle(element);
        let clippingAncestor = null;
        for (let parent = element.parentElement; parent; parent = parent.parentElement) {
          const overflowX = getComputedStyle(parent).overflowX;
          if (overflowX !== 'visible') {
            clippingAncestor = {element: identify(parent), overflowX,
              clientWidth: parent.clientWidth, scrollWidth: parent.scrollWidth};
            break;
          }
        }
        return {
          element: identify(element),
          left: Math.round(bounds.left + window.scrollX),
          right: Math.round(bounds.right + window.scrollX),
          width: Math.round(bounds.width),
          clientWidth: element.clientWidth, scrollWidth: element.scrollWidth,
          offsetWidth: element.offsetWidth,
          overflowX: style.overflowX, position: style.position,
          whiteSpace: style.whiteSpace, transform: style.transform,
          minWidth: style.minWidth, maxWidth: style.maxWidth, clippingAncestor
        };
      };
      diagnostics = {
        scrollX: window.scrollX,
        visualViewport: window.visualViewport ? {
          width: window.visualViewport.width, offsetLeft: window.visualViewport.offsetLeft,
          pageLeft: window.visualViewport.pageLeft, scale: window.visualViewport.scale
        } : null,
        root: measure(document.documentElement), body: measure(document.body),
        comparisonPoints: ['.analysis-assessment-scope', '#gapProfile', '#taxonomyTree']
          .map(selector => ({selector, measurement: measure(document.querySelector(selector))})),
        candidates: [...document.querySelectorAll('body *')]
          .filter(element => element.getClientRects().length)
          .filter(element => element.getBoundingClientRect().right + window.scrollX > clientWidth + 2
            || element.scrollWidth > element.clientWidth + 2)
          .slice(0, 12).map(measure)
      };
    }
    return {
      scrollWidth,
      clientWidth,
      overflowingElements,
      diagnostics,
      forcedColors: matchMedia('(forced-colors: active)').matches,
      reducedMotion: matchMedia('(prefers-reduced-motion: reduce)').matches
    };
  });
  assert(overflow.scrollWidth <= overflow.clientWidth + 2,
    `Viewport reflow failed at ${zoom}x: ${overflow.scrollWidth} > ${overflow.clientWidth}; `
      + `element bounds: ${JSON.stringify(overflow.overflowingElements)}; `
      + `diagnostics: ${JSON.stringify(overflow.diagnostics)}`);
  assert(overflow.reducedMotion, 'Reduced motion preference was not active');
  assert(forcedColors ? overflow.forcedColors : true, 'Forced-colors profile was not active');
  passed(`reflow at ${zoom}x`);
  if (forcedColors) passed('forced-colors media state');

  const taskHierarchy = await page.evaluate(() => {
    const left = document.getElementById('leftPanel');
    const right = document.getElementById('rightPanel');
    const row = left?.parentElement;
    const navigation = document.getElementById('applicationWorkspaces');
    const authorizedPages = [...new Set(Array.from(document.querySelectorAll(
      '#applicationWorkspaces [data-page], #applicationView [data-page], #applicationTools [data-page="graph"]'))
      .map(link => link.dataset.page))].sort();
    return {
      viewportWidth: window.innerWidth,
      leftTop: left?.getBoundingClientRect().top ?? Number.POSITIVE_INFINITY,
      rightTop: right?.getBoundingClientRect().top ?? Number.POSITIVE_INFINITY,
      rightPrecedesLeftInDom: Boolean(right && left
        && (right.compareDocumentPosition(left) & Node.DOCUMENT_POSITION_FOLLOWING)),
      leftPrecedesRightInDom: Boolean(left && right
        && (left.compareDocumentPosition(right) & Node.DOCUMENT_POSITION_FOLLOWING)),
      taskOrder: row?.dataset.taskOrder || '',
      sharedNavigationDisplayed: getComputedStyle(navigation).display !== 'none',
      authorizedPages
    };
  });
  if (taskHierarchy.viewportWidth < 992) {
    assert(taskHierarchy.rightTop <= taskHierarchy.leftTop,
      `Primary task must precede taxonomy browser at ${taskHierarchy.viewportWidth}px: `
      + `${taskHierarchy.rightTop} > ${taskHierarchy.leftTop}`);
    assert(taskHierarchy.rightPrecedesLeftInDom && taskHierarchy.taskOrder === 'primary-first',
      'Primary task must also precede the taxonomy browser in reading and focus order');
    passed('primary task precedes taxonomy browser visually and structurally');
    assert(taskHierarchy.sharedNavigationDisplayed,
      'Narrow viewport must retain the shared primary navigation after task interactions');
    assert(JSON.stringify(taskHierarchy.authorizedPages)
      === JSON.stringify(['analyze', 'architecture', 'dsl-editor', 'graph', 'versions']),
    `Shared navigation lost authorized destinations: ${JSON.stringify(taskHierarchy)}`);
    assert(await page.locator('.mobile-main-navigation:visible, #mobileMainNavigationSelect:visible').count() === 0,
      'The application exposes a second visible primary navigation');
    for (const destination of taskHierarchy.authorizedPages) {
      await navigateToPage(page, destination);
      assert(await page.locator(`#tab-${destination}`).isVisible(),
        `Work navigation did not reveal ${destination}`);
    }
    await navigateToPage(page, 'analyze');
    const requirement = page.locator('#applicationRequirementLink');
    await requirement.focus(); await page.keyboard.press('Enter');
    assert(await page.locator('#tab-analyze').isVisible(), 'Requirement link is not keyboard operable');
    const projects = page.locator('#applicationProjectsLink');
    await projects.focus();
    await page.evaluate(() => new Promise(resolve => requestAnimationFrame(resolve)));
    const bounds = await projects.boundingBox();
    // Firefox can report a CSS 44px target as 43.999996185302734px.
    assert(bounds && bounds.height >= 44 - 1e-4 && bounds.x >= 0
      && bounds.x + bounds.width <= taskHierarchy.viewportWidth + 1
      && await projects.evaluate(element => document.activeElement === element),
      `The Projects destination must remain a visible keyboard and touch target: ${JSON.stringify({bounds,
        viewportWidth:taskHierarchy.viewportWidth,focused:await projects.evaluate(element => document.activeElement === element)})}`);
    passed('shared navigation retains every destination and keyboard access after task interactions');
  } else {
    assert(taskHierarchy.leftPrecedesRightInDom && taskHierarchy.taskOrder === 'reference-first',
      'Desktop reading and focus order must match the left-to-right panel layout');
    passed('desktop panel reading order matches visual layout');
  }

  const expectedHttpFailure = failure => {
    if (rejectedAnalysis.matches(failure)) return true;
    if (failure.path === '/api/proposals/from-hypothesis') {
      if (role === 'USER' && failure.status === 403) return true;
      if (role !== 'USER' && failure.status === 409) return true;
    }
    return false;
  };
  const unexpected = httpFailures.filter(failure => !expectedHttpFailure(failure));
  rejectedAnalysis.assertComplete();
  assert(unexpected.length === 0, `Unexpected HTTP failures: ${JSON.stringify(unexpected)}`);
  passed('expected HTTP error states only');
  assert(externalRequests.length === 0,
    `External browser requests detected: ${externalRequests.join(', ')}`);
  assert(consoleErrors.length === 0,
    `Browser console errors: ${consoleErrors.join(' | ')}`);
  passed('local assets and clean console');

  return taskMeasurements;
}
