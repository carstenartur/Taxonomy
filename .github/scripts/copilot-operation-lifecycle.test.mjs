import test from 'node:test';
import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import vm from 'node:vm';

const root = new URL('../../taxonomy-app/src/main/resources/static/js/core/', import.meta.url);
const guard = await readFile(new URL('taxonomy-copilot-terminal-state.js', root), 'utf8');
const coordinator = await readFile(new URL('taxonomy-operation-coordinator.js', root), 'utf8');

// Execute both production listeners in loader order. Isolated guard tests cannot
// detect a guard that prevents the coordinator's real Retry button from working.
function fixture({ status = null, scores = null, start = 'request', provider = '', coordinatorInstalled = true } = {}) {
  const listeners = new Map();
  const timers = [];
  const requests = [];
  const operations = [];
  let enrichments = 0;
  const renderings = [];
  let starts = 0;
  function node(id = '') {
    const classes = new Set();
    const attributes = new Map();
    return {
      id, dataset: {}, style: {}, children: [], textContent: '', disabled: false,
      classList: {
        add(value) { classes.add(value); },
        remove(value) { classes.delete(value); },
        contains(value) { return classes.has(value); },
        toggle(value, on) { if (on) classes.add(value); else classes.delete(value); }
      },
      setAttribute(key, value) { attributes.set(key, String(value)); },
      getAttribute(key) { return attributes.get(key) ?? null; },
      appendChild(child) { this.children.push(child); },
      replaceChildren(...children) { this.children = children; },
      addEventListener(type, listener) { this['on' + type] = listener; },
      click() { return click(this); }
    };
  }
  const elements = Object.fromEntries([
    'copilotBtn', 'copilotSpinner', 'copilotContent', 'copilotPanel',
    'analyzeBtn', 'analyzeSpinner', 'interactiveMode', 'providerSelect', 'statusArea'
  ].map(id => [id, node(id)]));
  elements.providerSelect.value = provider;
  elements.interactiveMode.checked = true;
  elements.analyzeSpinner.classList.add('d-none');
  elements.copilotSpinner.classList.add('d-none');
  const C = { S: { currentScores: scores, lastAnalysisStatus: status }, runtime: {}, language: () => 'en' };
  const document = {
    getElementById(id) { return elements[id] || null; },
    createElement() { return node(); },
    createTextNode(text) { const value = node(); value.textContent = text; return value; },
    addEventListener(type, listener, capture = false) {
      if (!listeners.has(type)) listeners.set(type, []);
      listeners.get(type).push({ listener, capture });
    },
    removeEventListener(type, listener) {
      listeners.set(type, (listeners.get(type) || []).filter(entry => entry.listener !== listener));
    },
    dispatchEvent(event) {
      operations.push(event.detail);
      for (const entry of [...listeners.get(event.type) || []]) entry.listener(event);
    }
  };
  function click(target) {
    const event = {
      target: { closest(selector) { return selector === '#' + target.id ? target : null; } },
      prevented: false, stopped: false,
      preventDefault() { this.prevented = true; },
      stopImmediatePropagation() { this.stopped = true; }
    };
    for (const entry of [...listeners.get('click') || []].filter(entry => entry.capture)) {
      entry.listener(event);
      if (event.stopped) break;
    }
    if (!event.stopped && target.onclick) target.onclick(event);
    return event;
  }
  const window = {
    __TaxonomyAnalysisSessionContext: C,
    location: { origin: 'https://taxonomy.example', href: 'https://taxonomy.example/' },
    fetch(input, options) {
      return new Promise((resolve, reject) => requests.push({ input, options, resolve, reject }));
    },
    setTimeout(callback) { timers.push(callback); return timers.length; },
    TaxonomyAnalysis: { runCopilotFlow() { enrichments++; }, renderCopilotResult(result) { renderings.push(result); } },
    TaxonomyScoring: {
      runAnalysis() {
        starts++;
        if (start === 'noop') {
          elements.statusArea.textContent = 'Enter a requirement before starting analysis.';
          return;
        }
        if (start === 'throw') throw new Error('Analysis startup failed');
        window.fetch('/api/analyze', { method: 'POST' }).then(response => response.json())
          .then(result => { C.S.currentScores = result.scores; C.S.lastAnalysisStatus = result.status; })
          .catch(() => {});
      }
    }
  };
  const sandbox = vm.createContext({ window, document, Request, URL, Set,
    CustomEvent: class { constructor(type, options) { this.type = type; this.detail = options.detail; } } });
  vm.runInContext(guard, sandbox, { filename: 'taxonomy-copilot-terminal-state.js' });
  if (coordinatorInstalled) {
    vm.runInContext(coordinator, sandbox, { filename: 'taxonomy-operation-coordinator.js' });
  } else {
    // Model the legacy click handler while the ordered loader has not installed coordination.
    elements.copilotBtn.onclick = () => { enrichments++; };
  }
  function descendants(value) { return [value, ...value.children.flatMap(descendants)]; }
  async function flush() {
    await new Promise(resolve => setImmediate(resolve));
    while (timers.length) {
      timers.shift()();
      await new Promise(resolve => setImmediate(resolve));
    }
  }
  return {
    C, window, elements, requests, operations, flush,
    starts: () => starts, enrichments: () => enrichments, renderings,
    listeners: () => (listeners.get('taxonomy:operation-state') || []).length,
    click: () => click(elements.copilotBtn),
    async respond(result) {
      const request = requests.at(-1);
      assert.ok(request, 'A complete analysis request must actually have started');
      request.resolve({ ok: true, clone() { return this; }, json: async () => result });
      await flush();
    },
    retry() {
      const retry = descendants(elements.copilotContent).find(value => value.dataset.sessionControl === 'retry');
      assert.ok(retry, 'The failed operation must offer its real Retry control');
      retry.click();
    }
  };
}

test('complete analysis gates retained report rendering and releases its listener', async () => {
  const f = fixture(); f.click();
  assert.equal(f.requests.length, 1);
  assert.equal(f.enrichments(), 0);
  await f.respond({ status: 'SUCCESS', scores: { BP: 80 } });
  assert.equal(f.enrichments(), 0);
  assert.equal(f.renderings.length, 1);
  assert.equal(f.listeners(), 0);
});

for (const status of ['PARTIAL', 'ERROR', 'CANCELLED']) {
  test(`real Retry starts one new analysis after ${status}, never reusing partial scores`, async () => {
    const f = fixture(); f.click();
    await f.respond({ status, scores: { BP: 40 } });
    assert.equal(f.enrichments(), 0);
    f.retry();
    assert.equal(f.requests.length, 2, 'Retry must reach the coordinator, not be blocked by the earlier guard');
    assert.equal(f.enrichments(), 0);
    await f.respond({ status: 'SUCCESS', scores: { BP: 80 } });
    assert.equal(f.enrichments(), 0);
    assert.equal(f.renderings.length, 1);
    assert.equal(f.listeners(), 0);
  });
}

for (const status of [undefined, 'UNKNOWN', 'IN_PROGRESS', 'IMPORTED']) {
  test(`a response with ${status} status and scores cannot authorize enrichment`, async () => {
    const f = fixture(); f.click();
    await f.respond({ status, scores: { BP: 40 } });
    assert.equal(f.enrichments(), 0);
    assert.equal(f.operations.at(-1).status, 'FAILED');
    assert.equal(f.elements.copilotBtn.disabled, false);
    assert.equal(f.listeners(), 0);
  });
}

for (const start of ['noop', 'throw']) {
  test(`a ${start} startup releases Copilot controls and listener without a timeout`, async () => {
    const f = fixture({ start }); f.click(); await f.flush();
    assert.equal(f.starts(), 1);
    assert.equal(f.requests.length, 0);
    assert.equal(f.enrichments(), 0);
    assert.equal(f.elements.copilotBtn.disabled, false);
    assert.equal(f.elements.copilotSpinner.classList.contains('d-none'), true);
    assert.equal(f.listeners(), 0, 'A failed start must not capture a later unrelated analysis');
  });
}

test('completed shared scores remain reusable without another main analysis', () => {
  const f = fixture({ status: 'SUCCESS', scores: { BP: 80 } });
  assert.equal(f.click().prevented, false);
  assert.equal(f.requests.length, 0);
});

test('partial results with MANUAL selected cannot start an automatic analysis', () => {
  const f = fixture({ status: 'PARTIAL', scores: { BP: 40 }, provider: 'MANUAL' }); f.click();
  assert.equal(f.requests.length, 0);
  assert.equal(f.enrichments(), 0);
  assert.equal(f.listeners(), 0);
  assert.equal(f.elements.copilotBtn.disabled, false);
});

for (const status of [null, '', 'UNKNOWN', 'IN_PROGRESS']) {
  test(`score-bearing ${String(status)} state fails closed before coordinator installation`, () => {
    const f = fixture({ status, scores: { BP: 40 }, coordinatorInstalled: false });
    assert.equal(f.click().prevented, true);
    assert.equal(f.enrichments(), 0, 'Legacy enrichment must require explicit authoritative status');
    assert.equal(f.requests.length, 0);
  });
}
for (const status of ['SUCCESS', 'IMPORTED']) {
  test(`${status} evidence remains usable before coordinator installation`, () => {
    const f = fixture({ status, scores: { BP: 40 }, coordinatorInstalled: false });
    assert.equal(f.click().prevented, false);
    assert.equal(f.enrichments(), 1);
    assert.equal(f.requests.length, 0);
  });
}
for (const status of [null, '', 'UNKNOWN']) {
  test(`unconfirmed ${String(status)} evidence does not bypass MANUAL provider preflight`, () => {
    const f = fixture({ status, scores: { BP: 40 }, provider: 'MANUAL' });
    assert.equal(f.click().prevented, true);
    assert.equal(f.enrichments(), 0);
    assert.equal(f.requests.length, 0);
  });
}


test('coordinator success renders retained server reports without invoking a browser follow-up', async () => {
  const f = fixture(); const copilot = { schemaVersion: 2, state: 'COMPLETED', notes: ['Retained evidence'] };
  f.click(); await f.respond({ status: 'SUCCESS', scores: { BP: 80 }, copilot });
  assert.equal(f.enrichments(), 0);
  assert.equal(f.renderings.length, 1);
  assert.equal(f.renderings[0], copilot);
  assert.equal(f.elements.copilotBtn.disabled, false);
  assert.equal(f.listeners(), 0);
});

const requirementCopilotSource = await readFile(new URL(
  '../../taxonomy-app/src/main/resources/static/js/portfolio/requirement-copilot.js', import.meta.url), 'utf8');

function savedOperation(overrides = {}) {
  return {
    operationId: 'retained-operation', projectId: 7, requirementId: 11, profile: 'EXHAUSTIVE',
    costPolicy: 'METERED', autopilot: false, provider: 'CUSTOM_OPENAI', maxArchitectureNodes: 25,
    verificationPasses: 2, completedPasses: 0, status: 'RUNNING', proposeSolutions: true,
    proposeProducts: true, selectedSnapshotId: null,
    message: 'Copilot is analyzing the requirement (0/2 passes complete).',
    jobs: [{ id: 'pass-1', projectId: 7, status: 'RUNNING', provider: 'CUSTOM_OPENAI',
      createdAt: '2026-11-30T05:00:00Z', startedAt: '2026-11-30T05:00:01Z', completedAt: null,
      totalItems: 1, successfulItems: 0, partialItems: 0, failedItems: 0, errorSummary: null,
      items: [{ id: 21, requirementId: 11, requirementKey: 'REQ-11', requirementVersionId: 44,
        requirementVersionNumber: 1, status: 'RUNNING', snapshotId: null, attempt: 1,
        startedAt: '2026-11-30T05:00:01Z', completedAt: null, errorMessage: null }] }],
    automaticSteps: [], humanReviewRequired: ['Review mappings'], ...overrides
  };
}

function requirementFixture({ locale = 'de', operation = savedOperation(), continuation = {
  available: false, reason: 'No retained continuation'
}, account = {
  architectureMutationAllowed: true, analysisExecutionAllowed: true
} } = {}) {
  const elements = new Map(), listeners = new Map(), timers = [], requests = [], observations = [];
  let resumeResult = operation, cancelResult = savedOperation({ status: 'CANCELLED' });
  const nodes = (id, tag = 'div') => {
    if (elements.has(id)) return elements.get(id);
    const classes = new Set(), attributes = new Map(), events = new Map();
    const value = {
      id, tagName: tag.toUpperCase(), dataset: {}, style: {}, children: [], textContent: '', disabled: false, open: false,
      value: id === 'copilotProfile' ? 'EXHAUSTIVE' : '',
      classList: {
        add(...names) { names.forEach(name => classes.add(name)); },
        remove(...names) { names.forEach(name => classes.delete(name)); },
        contains: name => classes.has(name),
        toggle(name, on) { if (on) classes.add(name); else classes.delete(name); }
      },
      setAttribute(name, text) { attributes.set(name, String(text)); },
      getAttribute: name => attributes.get(name) ?? null,
      removeAttribute(name) { attributes.delete(name); },
      appendChild(child) { this.children.push(child); return child; },
      replaceChildren(...children) { this.children = children; },
      querySelectorAll(selector) {
        const descendants = this.children.flatMap(child => [child, ...child.querySelectorAll('*')]);
        return selector === '*' ? descendants : descendants.filter(child => child.tagName === selector.toUpperCase());
      }, focus() {},
      addEventListener(type, listener) { events.set(type, listener); },
      fire(type) { return events.get(type)?.({ target: this }); }
    };
    elements.set(id, value);
    return value;
  };
  const document = {
    readyState: 'loading', documentElement: { lang: locale }, getElementById: nodes,
    createElement: tag => nodes(Symbol(), tag), querySelectorAll: () => [],
    addEventListener(type, listener) { listeners.set(type, listener); }
  };
  const location = new URL('https://taxonomy.example/projects/7/requirements/11?lang=' + locale);
  location.replace = value => requests.push({ kind: 'navigation', url: String(value) });
  const window = {
    location, TaxonomyUtils: { escapeHtml: String },
    TaxonomyRequirementDetail: { whenReady: async () => {} },
    TaxonomyPortfolioApi: {
      getAccount: async () => account,
      getAnalysisContinuation: async () => continuation,
      continueAnalysis: async (projectId, jobId, itemId, decision) => {
        requests.push({ kind: 'continue', projectId, jobId, itemId, decision });
      }
    },
    TaxonomyCopilotApi: {
      status: async () => ({ manualCopilotReady: true, autopilotReady: false }),
      latest: async () => operation,
      get: async (projectId, operationId) => {
        requests.push({ kind: 'get', projectId, operationId });
        const result = observations.shift();
        if (result instanceof Error) throw result;
        assert.ok(result, 'An explicit server observation is required for this poll');
        return result;
      },
      resume: async (projectId, operationId) => {
        requests.push({ kind: 'resume', projectId, operationId });
        if (resumeResult instanceof Error) throw resumeResult;
        return resumeResult;
      },
      cancel: async (projectId, operationId) => {
        requests.push({ kind: 'cancel', projectId, operationId });
        if (cancelResult instanceof Error) throw cancelResult;
        return cancelResult;
      },
      start: async (projectId, requirementId, request) => {
        requests.push({ kind: 'start', projectId, requirementId, request });
        return savedOperation();
      }
    },
    setTimeout(callback, delay) { timers.push({ callback, delay }); return timers.length; }
  };
  vm.runInNewContext(requirementCopilotSource, { window, document, URL, URLSearchParams, Set, Date });
  return {
    nodes, requests, window, timers,
    initialize: () => listeners.get('DOMContentLoaded')(),
    resumeWith: result => { resumeResult = result; }, cancelWith: result => { cancelResult = result; },
    observe: result => { observations.push(result); },
    async poll(result) {
      observations.push(result);
      const reads = requests.filter(request => request.kind === 'get').length;
      for (let attempt = 0; attempt < 10; attempt++) {
        const timer = timers.shift();
        assert.ok(timer, 'The active operation must retain its observation loop');
        assert.ok(timer.delay >= 1500, 'Status retries must retain their polling backoff');
        timer.callback();
        await new Promise(resolve => setImmediate(resolve));
        if (requests.filter(request => request.kind === 'get').length > reads) return;
      }
      assert.fail('No active status poll remained after discarding superseded timers');
    }
  };
}

for (const [status, expected, message] of [
  ['PENDING', 'Ausstehend', 'Copilot is queued (0/2 passes complete).'],
  ['RUNNING', 'Wird ausgeführt', 'Copilot is analyzing the requirement (0/2 passes complete).'],
  ['SUCCESS', 'Erfolgreich', 'Full analysis is complete and ready for human review.'],
  ['PARTIAL', 'Teilergebnis', 'Analysis completed with partial results; review warnings and failed passes.'],
  ['FAILED', 'Fehlgeschlagen', 'All Copilot passes failed. The persisted jobs can be retried safely.'],
  ['CANCELLED', 'Abgebrochen', 'Copilot was cancelled. Completed immutable snapshots remain available.']
]) {
  test(`saved requirement ${status} uses German status and routine message without altering authoritative state`, async () => {
    const f = requirementFixture({ operation: savedOperation({ status, message, jobs: [] }) });
    await f.initialize();
    assert.equal(f.nodes('copilotOperationStatus').textContent, expected);
    assert.notEqual(f.nodes('copilotOperationMessage').textContent, message);
    assert.match(f.nodes('copilotOperationMessage').textContent, /Copilot|Analyse/i);
    assert.equal(f.nodes('copilotOperation').getAttribute('data-operation-status'), status);
  });
}

test('German finalization uses localized routine text with all recorded passes complete', async () => {
  const f = requirementFixture({ operation: savedOperation({ completedPasses: 2, jobs: [],
    message: 'Copilot is finalizing the recorded analysis results.' }) });
  await f.initialize();
  assert.match(f.nodes('copilotOperationMessage').textContent, /Analyseergebnisse/);
  assert.doesNotMatch(f.nodes('copilotOperationMessage').textContent, /finalizing/);
  assert.equal(f.nodes('copilotProgress').getAttribute('aria-valuenow'), null,
    'Completed passes do not make still-active result finalization determinate');
});

test('the current running message localizes its recovery guidance without exposing worker terminology', async () => {
  const message = 'Copilot is analyzing the requirement (0/2 passes complete). If execution was interrupted, check the item\'s journal recovery; a live claim must expire and uncertain provider attempts need an explicit decision.';
  const f = requirementFixture({ operation: savedOperation({ status: 'RUNNING', message, jobs: [] }) });
  await f.initialize();
  assert.match(f.nodes('copilotOperationMessage').textContent, /Copilot analysiert die Anforderung \(0\/2 Durchläufe abgeschlossen\)/);
  assert.match(f.nodes('copilotOperationMessage').textContent, /Verarbeitung unterbrochen/);
  assert.doesNotMatch(f.nodes('copilotOperationMessage').textContent, /live claim|journal recovery|If execution/);
  assert.equal(f.nodes('copilotOperation').getAttribute('data-operation-status'), 'RUNNING');
  assert.equal(f.requests.filter(request => request.kind === 'resume').length, 0);
});

test('a routine message with an unrecognized additional diagnostic is not truncated during localization', async () => {
  const message = 'Copilot is analyzing the requirement (0/2 passes complete). PROVIDER_NEW_CODE: retain this diagnostic.';
  const f = requirementFixture({ operation: savedOperation({ status: 'RUNNING', message, jobs: [] }) });
  await f.initialize();
  assert.equal(f.nodes('copilotOperationMessage').textContent, message);
});

test('a read-only user receives running guidance without a reference to a hidden recovery control', async () => {
  const message = 'Copilot is analyzing the requirement (0/2 passes complete). If execution was interrupted, check the item\'s journal recovery; a live claim must expire and uncertain provider attempts need an explicit decision.';
  const f = requirementFixture({account: {architectureMutationAllowed: false, analysisExecutionAllowed: false},
    operation: savedOperation({status: 'RUNNING', message})});
  await f.initialize();
  assert.match(f.nodes('copilotOperationMessage').textContent, /später zurückkehren/);
  assert.doesNotMatch(f.nodes('copilotOperationMessage').textContent, /Verarbeitung unterbrochen\?|Wiederherstellungsoptionen/);
  assert.equal(f.nodes('copilotRecovery').classList.contains('d-none'), true);
});

for (const status of ['RUNNING', 'PARTIAL', 'FAILED']) {
  test(`saved requirement preserves an unknown ${status} diagnostic verbatim`, async () => {
    const message = 'PROVIDER_NEW_CODE: unrecognized provider explanation <retained>';
    const f = requirementFixture({ operation: savedOperation({ status, message, jobs: [] }) });
    await f.initialize();
    assert.equal(f.nodes('copilotOperationMessage').textContent, message);
  });
}

test('a failed saved requirement keeps the precise item budget error ahead of routine summaries', async () => {
  const operation = savedOperation({ status: 'FAILED', message:
    'All Copilot passes failed. The persisted jobs can be retried safely.' });
  operation.jobs[0].status = 'FAILED';
  operation.jobs[0].errorSummary = 'A provider call failed';
  operation.jobs[0].items[0].status = 'FAILED';
  operation.jobs[0].items[0].errorMessage = 'PROMPT_BUDGET_EXCEEDED: 8132 requested; limit 8000';
  const f = requirementFixture({ operation }); await f.initialize();
  assert.equal(f.nodes('copilotOperationMessage').textContent,
    'PROMPT_BUDGET_EXCEEDED: 8132 requested; limit 8000');
  assert.equal(f.nodes('copilotOperation').getAttribute('role'), 'alert');
});

for (const [status, completedPasses, percentage] of [
  ['CANCELLED', 0, '0'], ['CANCELLED', 1, '50'], ['FAILED', 0, '0'], ['FAILED', 1, '50'],
  ['PARTIAL', 0, '0'], ['PARTIAL', 1, '50'], ['PARTIAL', 2, '100'], ['SUCCESS', 2, '100']
]) {
  test(`${status} with ${completedPasses}/2 saved passes reports ${percentage}% pass progress`, async () => {
    const f = requirementFixture({ operation: savedOperation({ status, completedPasses, jobs: [] }) });
    await f.initialize();
    assert.equal(f.nodes('copilotProgress').getAttribute('aria-valuenow'), percentage);
    assert.equal(f.nodes('copilotProgressBar').style.width, percentage + '%');
    assert.equal(f.nodes('copilotOperationProgress').textContent,
      completedPasses + ' / 2 Durchläufe abgeschlossen');
    assert.doesNotMatch(f.nodes('copilotProgressBar').className, /animated/);
  });
}

test('German reconnection preserves the last pass count and raw connection diagnostic while polling continues', async () => {
  const f = requirementFixture({ operation: savedOperation({ completedPasses: 1 }) });
  await f.initialize();
  await f.poll(new Error('HTTP 503: status store unavailable'));
  assert.equal(f.nodes('copilotOperationStatus').textContent, 'Verbindung wird wiederhergestellt');
  assert.doesNotMatch(f.nodes('copilotOperationPhase').textContent, /RECONNECTING/);
  assert.match(f.nodes('copilotReconnectMessage').textContent, /HTTP 503: status store unavailable/);
  assert.equal(f.nodes('copilotProgress').getAttribute('aria-valuenow'), null);
  assert.match(f.nodes('copilotProgress').getAttribute('aria-valuetext'), /1 \/ 2/);
  await f.poll(savedOperation({ completedPasses: 2, status: 'PARTIAL', jobs: [] }));
  assert.equal(f.nodes('copilotOperation').getAttribute('data-operation-status'), 'PARTIAL');
  assert.equal(f.nodes('copilotReconnect').classList.contains('d-none'), true);
  assert.equal(f.requests.filter(request => request.kind === 'get').length, 2);
  assert.equal(f.requests.filter(request => request.kind === 'resume').length, 0);
});

for (const status of ['PENDING', 'RUNNING']) {
  test(`${status} saved work offers collapsed explicit recovery while normal observation continues`, async () => {
    const operation = savedOperation({ status });
    operation.jobs[0].status = status;
    const f = requirementFixture({ operation }); await f.initialize();
    assert.equal(f.nodes('copilotRecovery').open, false);
    assert.equal(f.nodes('copilotRecovery').classList.contains('d-none'), false);
    assert.equal(f.nodes('copilotRecoveryHeading').textContent, 'Verarbeitung unterbrochen?');
    assert.match(f.nodes('copilotRecoveryHint').textContent, /Unterbrechung/);
    assert.equal(f.nodes('copilotResume').disabled, true);
    await f.nodes('copilotResume').fire('click');
    assert.equal(f.requests.filter(request => request.kind === 'resume').length, 0);
    await f.poll(operation);
    assert.equal(f.nodes('copilotResume').disabled, true);
    assert.equal(f.requests.filter(request => request.kind === 'get').length, 1);
    assert.ok(f.timers.length, 'The recovery disclosure must not stop normal status polling');
  });

  test(`explicit recovery of interrupted ${status} uses the retained operation, never a new run`, async () => {
    const operation = savedOperation({ status }); operation.jobs[0].status = status;
    const f = requirementFixture({ operation }); await f.initialize();
    f.nodes('copilotProfile').value = 'STANDARD';
    f.nodes('copilotForce').checked = true;
    f.nodes('copilotRecovery').open = true;
    await f.nodes('copilotRecovery').fire('toggle');
    assert.equal(f.nodes('copilotResume').disabled, false);
    f.resumeWith(savedOperation());
    await f.nodes('copilotResume').fire('click');
    assert.deepEqual(f.requests.filter(request => request.kind !== 'get'),
      [{ kind: 'resume', projectId: 7, operationId: 'retained-operation' }]);
    assert.equal(f.nodes('copilotRecovery').open, false,
      'Once the recovery command is accepted, return to observation');
    assert.equal(f.nodes('copilotResume').disabled, true);
    assert.ok(f.timers.length);
  });
}

for (const status of ['PARTIAL']) {
  test(`${status} saved work with remaining passes stays explicitly recoverable and keeps its diagnostic`, async () => {
    const message = 'ORIGINAL_PASS_ERROR: retained work remains';
    const operation = savedOperation({ status, message, completedPasses: 1 });
    operation.jobs[0].status = status;
    operation.jobs[0].items[0].status = status;
    operation.jobs[0].items[0].errorMessage = message;
    const f = requirementFixture({ operation }); await f.initialize();
    assert.equal(f.nodes('copilotOperationMessage').textContent, message);
    assert.equal(f.nodes('copilotProgress').getAttribute('aria-valuenow'), '50');
    f.nodes('copilotRecovery').open = true;
    await f.nodes('copilotRecovery').fire('toggle');
    assert.equal(f.nodes('copilotResume').disabled, false);
    f.resumeWith(savedOperation({ completedPasses: 1 }));
    await f.nodes('copilotResume').fire('click');
    assert.deepEqual(f.requests, [{ kind: 'resume', projectId: 7, operationId: 'retained-operation' }]);
    assert.equal(f.nodes('copilotOperation').getAttribute('data-operation-status'), 'RUNNING');
  });
}

for (const [status, locale, profile, passes] of [
  ['FAILED', 'de', 'FULL', 1], ['FAILED', 'en', 'STANDARD', 1],
  ['CANCELLED', 'de', 'EXHAUSTIVE', 2], ['CANCELLED', 'en', 'FULL', 1]
]) {
  test(`${locale} ${status} without a result offers an explicit new paid analysis instead of reusing the terminal operation`, async () => {
    const operation = savedOperation({status, profile: 'FULL', verificationPasses: 1, completedPasses: 0});
    operation.jobs[0].status = operation.jobs[0].items[0].status = status;
    const f = requirementFixture({operation, locale});
    const starts = [];
    let finishStart;
    f.window.TaxonomyCopilotApi.start = async (projectId, requirementId, request) => {
      starts.push({projectId, requirementId, request});
      await new Promise(resolve => {finishStart = resolve;});
      // The normal idempotent API retains terminal work unless the caller explicitly requests a new run.
      return request.force ? savedOperation({operationId: 'new-paid-operation', profile, verificationPasses: passes}) : operation;
    };
    await f.initialize();
    assert.equal(starts.length, 0, 'Merely observing a failed or cancelled operation must not repeat provider work');
    f.nodes('copilotProfile').value = profile;
    f.nodes('copilotForce').checked = false;
    const label = f.nodes('copilotRunLabel').textContent;
    const hint = f.nodes('copilotNewRunHint').textContent;
    const describedBy = f.nodes('copilotRun').getAttribute('aria-describedby');
    const started = f.nodes('copilotRun').fire('click');
    await f.nodes('copilotRun').fire('click');
    assert.equal(starts.length, 1, 'A second click while the new run is being admitted must not create another paid run');
    finishStart(); await started;
    assert.equal(f.nodes('copilotOperation').getAttribute('data-operation-id'), 'new-paid-operation',
      'The explicit new-run action must not return to the unchanged idempotent terminal operation');
    assert.equal(starts[0].request.force, true);
    assert.equal(starts[0].request.profile, profile);
    assert.equal(starts[0].request.verificationPasses, passes);
    assert.equal(starts[0].request.proposeSolutions, profile !== 'STANDARD');
    assert.equal(label, locale === 'de' ? 'Neue Vollanalyse starten' : 'Start a new full analysis');
    assert.match(hint, locale === 'de' ? /erneute KI-Aufrufe.*Kosten/ : /new AI calls.*costs/);
    assert.match(describedBy, /copilotNewRunHint/);
    assert.equal(f.nodes('copilotRunLabel').textContent, locale === 'de' ? 'Vollanalyse starten' : 'Run full analysis');
    assert.equal(f.nodes('copilotNewRunHint').classList.contains('d-none'), true);
    assert.equal(f.nodes('copilotRun').disabled, true);
  });
}

test('failed work without a saved result cannot offer the terminal no-op as processing recovery', async () => {
  const f = requirementFixture({operation: savedOperation({status: 'FAILED', completedPasses: 0, jobs: []})});
  await f.initialize();
  assert.equal(f.nodes('copilotRecovery').classList.contains('d-none'), true);
  f.nodes('copilotRecovery').open = true; await f.nodes('copilotRecovery').fire('toggle');
  await f.nodes('copilotResume').fire('click');
  assert.equal(f.requests.filter(request => request.kind === 'resume').length, 0);
});

for (const status of ['PENDING', 'RUNNING', 'PARTIAL', 'SUCCESS', 'FAILED', 'CANCELLED']) {
  test(`${status} with retained result evidence does not implicitly authorize a forced new analysis`, async () => {
    const operation = savedOperation({status, completedPasses: 1});
    operation.jobs[0].status = status;
    operation.jobs[0].items[0].status = 'PARTIAL';
    operation.jobs[0].items[0].snapshotId = 'retained-partial-snapshot';
    const f = requirementFixture({operation}); await f.initialize();
    assert.equal(f.nodes('copilotRunLabel').textContent, 'Vollanalyse starten');
    assert.equal(f.nodes('copilotNewRunHint').classList.contains('d-none'), true);
    await f.nodes('copilotRun').fire('click');
    const starts = f.requests.filter(request => request.kind === 'start');
    assert.equal(starts.length, ['PENDING', 'RUNNING'].includes(status) ? 0 : 1);
    if (starts.length) assert.equal(starts[0].request.force, false);
  });
}

for (const status of ['SUCCESS', 'CANCELLED']) {
  test(`${status} saved operation cannot be resumed from a stale recovery action`, async () => {
    const f = requirementFixture({ operation: savedOperation({ status, completedPasses: 2,
      selectedSnapshotId: status === 'SUCCESS' ? 'selected-snapshot' : null, jobs: [] }) });
    await f.initialize();
    assert.equal(f.nodes('copilotRecovery').classList.contains('d-none'), true);
    assert.equal(f.nodes('copilotResume').disabled, true);
    f.nodes('copilotRecovery').open = true;
    await f.nodes('copilotRecovery').fire('toggle');
    await f.nodes('copilotResume').fire('click');
    assert.equal(f.requests.filter(request => request.kind === 'resume').length, 0);
    assert.equal(f.nodes('copilotResultActions').classList.contains('d-none'), status !== 'SUCCESS');
    if (status === 'SUCCESS') assert.match(f.nodes('copilotOpenResult').href, /snapshot=selected-snapshot/);
  });
}

test('recorded successful passes without selected result retain explicit finalization recovery', async () => {
  const f = requirementFixture({ operation: savedOperation({ status: 'SUCCESS', completedPasses: 2,
    selectedSnapshotId: null, jobs: [] }) });
  await f.initialize();
  f.nodes('copilotRecovery').open = true;
  await f.nodes('copilotRecovery').fire('toggle');
  assert.equal(f.nodes('copilotResume').disabled, false);
  f.resumeWith(savedOperation({ status: 'SUCCESS', completedPasses: 2, selectedSnapshotId: 'recovered-snapshot', jobs: [] }));
  await f.nodes('copilotResume').fire('click');
  assert.equal(f.requests.filter(request => request.kind === 'resume').length, 1);
  assert.match(f.nodes('copilotOpenResult').href, /snapshot=recovered-snapshot/);
});

test('cancelling keeps recovery blocked until the authoritative result and preserves incomplete progress', async () => {
  const f = requirementFixture(); await f.initialize();
  let finishCancel;
  f.cancelWith(new Promise(resolve => { finishCancel = resolve; }));
  const cancelled = f.nodes('copilotCancel').fire('click');
  assert.equal(f.nodes('copilotOperationStatus').textContent, 'Wird abgebrochen');
  f.nodes('copilotRecovery').open = true;
  await f.nodes('copilotRecovery').fire('toggle');
  assert.equal(f.nodes('copilotResume').disabled, true);
  await f.nodes('copilotResume').fire('click');
  assert.equal(f.requests.filter(request => request.kind === 'resume').length, 0);
  finishCancel(savedOperation({ status: 'CANCELLED', completedPasses: 0, jobs: [] }));
  await cancelled;
  assert.equal(f.nodes('copilotProgress').getAttribute('aria-valuenow'), '0');
  assert.equal(f.nodes('copilotRecovery').classList.contains('d-none'), true);
});

test('saved requirement cannot start a second Copilot operation while its current operation is active', async () => {
  const f = requirementFixture(); await f.initialize();
  await f.nodes('copilotRun').fire('click');
  assert.equal(f.requests.filter(request => request.kind === 'start').length, 0);
  assert.equal(f.nodes('copilotRun').disabled, true);
});

test('opening recovery cannot grant missing edit permission', async () => {
  const f = requirementFixture({ account: { architectureMutationAllowed: false, analysisExecutionAllowed: true } });
  await f.initialize();
  f.nodes('copilotRecovery').open = true;
  await f.nodes('copilotRecovery').fire('toggle');
  await f.nodes('copilotResume').fire('click');
  assert.equal(f.nodes('copilotRecovery').classList.contains('d-none'), true);
  assert.equal(f.nodes('copilotResume').disabled, true);
  assert.equal(f.requests.filter(request => request.kind === 'resume').length, 0);
  assert.equal(f.nodes('copilotCancel').disabled, false, 'An authorized analyst can still cancel active analysis');
});

test('partial-result continuation remains available for actual saved search work independently of recovery disclosure', async () => {
  const operation = savedOperation({ status: 'PARTIAL', profile: 'FULL', verificationPasses: 1,
    completedPasses: 1, selectedSnapshotId: 'partial-snapshot' });
  operation.jobs[0].status = operation.jobs[0].items[0].status = 'PARTIAL';
  operation.jobs[0].items[0].snapshotId = 'partial-snapshot';
  const continuation = { available: true, snapshotId: 'partial-snapshot', requirementVersionId: 44,
    continuationId: 'retained-search', continuationVersion: 7, state: 'PARTIAL', reason: 'Search work remains' };
  const f = requirementFixture({ operation, continuation }); await f.initialize();
  await new Promise(resolve => setImmediate(resolve));
  const button = f.nodes('copilotContinuationActions').children.flatMap(node => node.children)
    .find(node => node.dataset.sessionControl === 'continue-analysis-pass');
  assert.ok(button, 'The saved partial pass must expose its server-authorized continuation');
  assert.equal(button.disabled, false);
  assert.equal(f.nodes('copilotRecovery').open, false);
  f.resumeWith(savedOperation({ verificationPasses: 1, profile: 'FULL' }));
  await button.fire('click');
  assert.deepEqual(f.requests, [
    { kind: 'continue', projectId: 7, jobId: 'pass-1', itemId: 21, decision: continuation },
    { kind: 'resume', projectId: 7, operationId: 'retained-operation' }
  ]);
  assert.equal(f.nodes('copilotRun').disabled, true);
});

test('an uncertain recovery response is observed without automatically repeating the recovery command', async () => {
  const f = requirementFixture(); await f.initialize();
  f.nodes('copilotRecovery').open = true; await f.nodes('copilotRecovery').fire('toggle');
  f.resumeWith(new Error('HTTP 502: recovery response lost'));
  f.observe(savedOperation());
  await f.nodes('copilotResume').fire('click');
  assert.deepEqual(f.requests.map(request => request.kind), ['resume', 'get']);
  assert.equal(f.nodes('copilotError').textContent, 'HTTP 502: recovery response lost');
  await f.poll(savedOperation({ status: 'PARTIAL', completedPasses: 2, jobs: [] }));
  assert.equal(f.requests.filter(request => request.kind === 'resume').length, 1);
  assert.equal(f.nodes('copilotRun').disabled, false);
});

test('an in-flight recovery cannot be submitted twice even if the disclosure is reopened', async () => {
  const f = requirementFixture(); await f.initialize();
  let finish;
  f.resumeWith(new Promise(resolve => { finish = resolve; }));
  f.nodes('copilotRecovery').open = true; await f.nodes('copilotRecovery').fire('toggle');
  const request = f.nodes('copilotResume').fire('click');
  f.nodes('copilotRecovery').open = true; await f.nodes('copilotRecovery').fire('toggle');
  assert.equal(f.nodes('copilotResume').disabled, true);
  await f.nodes('copilotResume').fire('click');
  assert.equal(f.requests.filter(request => request.kind === 'resume').length, 1);
  finish(savedOperation()); await request;
  assert.equal(f.nodes('copilotRecovery').open, false);
});

test('detailed progress receives the exact authoritative operation and terminal transition in its own surface', async () => {
  const operation = savedOperation();
  const updates = [];
  const f = requirementFixture({ operation });
  f.window.TaxonomyCopilotProgress = { update: context => updates.push(context) };
  await f.initialize();
  assert.equal(updates.length, 1);
  assert.equal(updates[0].operation, operation);
  assert.equal(updates[0].element, f.nodes('copilotDetailedProgress'));
  assert.equal(updates[0].locale, 'de');
  const completed = savedOperation({ status: 'PARTIAL', completedPasses: 1, jobs: [] });
  await f.poll(completed);
  assert.equal(updates.length, 2);
  assert.equal(updates[1].operation, completed);
  assert.equal(f.nodes('copilotProgress').getAttribute('aria-valuenow'), '50',
    'Detailed observation must not substitute its own invented percentage for recorded pass progress');
});

for (const observedStatus of ['RUNNING', 'PARTIAL']) {
  test(`uncertain recovery from PARTIAL keeps mutation controls locked until an authoritative ${observedStatus} observation`, async () => {
    const f = requirementFixture({ operation: savedOperation({status: 'PARTIAL', completedPasses: 1, jobs: []}) });
    const detailBusy = [];
    f.window.TaxonomyRequirementDetail.setCopilotBusy = busy => detailBusy.push(busy);
    await f.initialize();
    f.nodes('copilotRecovery').open = true; await f.nodes('copilotRecovery').fire('toggle');
    f.resumeWith(Object.assign(new Error('HTTP 502: recovery response lost'), {status: 502}));
    f.observe(Object.assign(new Error('HTTP 503: status unavailable'), {status: 503}));
    await f.nodes('copilotResume').fire('click');
    assert.equal(f.nodes('copilotOperation').getAttribute('data-operation-status'), 'RECONNECTING');
    assert.equal(f.nodes('copilotRun').disabled, true);
    assert.equal(detailBusy.at(-1), true);
    assert.equal(f.nodes('copilotResume').disabled, true);
    await f.nodes('copilotRun').fire('click');
    await f.nodes('copilotResume').fire('click');
    await f.nodes('copilotCancel').fire('click');
    assert.deepEqual(f.requests.map(request => request.kind), ['resume', 'get']);
    await f.nodes('copilotRetryStatus').fire('click');
    assert.equal(f.nodes('copilotRun').disabled, true, 'Retrying the connection is not a successful observation');
    await f.poll(savedOperation({status: observedStatus, completedPasses: 1, jobs: []}));
    assert.equal(f.nodes('copilotRun').disabled, observedStatus === 'RUNNING');
    assert.equal(detailBusy.at(-1), observedStatus === 'RUNNING');
    assert.equal(f.nodes('copilotReconnect').classList.contains('d-none'), true);
    f.nodes('copilotRecovery').open = true; await f.nodes('copilotRecovery').fire('toggle');
    assert.equal(f.nodes('copilotResume').disabled, false, 'An authoritative observation restores explicit recovery eligibility');
  });
}

for (const observedStatus of ['RUNNING', 'PARTIAL', 'FAILED']) {
  test(`an open cancel request keeps mutation controls locked through a concurrent ${observedStatus} poll`, async () => {
    const f = requirementFixture(); await f.initialize();
    let finishCancel;
    f.cancelWith(new Promise(resolve => {finishCancel = resolve;}));
    const cancellation = f.nodes('copilotCancel').fire('click');
    await f.poll(savedOperation({status: observedStatus, jobs: []}));
    assert.equal(f.nodes('copilotOperation').getAttribute('data-operation-status'),
      observedStatus === 'RUNNING' ? 'CANCELLING' : observedStatus);
    assert.equal(f.nodes('copilotRun').disabled, true);
    assert.equal(f.nodes('copilotCancel').disabled, true);
    f.nodes('copilotRecovery').open = true; await f.nodes('copilotRecovery').fire('toggle');
    assert.equal(f.nodes('copilotResume').disabled, true);
    await f.nodes('copilotResume').fire('click');
    await f.nodes('copilotCancel').fire('click');
    await f.nodes('copilotRun').fire('click');
    assert.deepEqual(f.requests.map(request => request.kind), ['cancel', 'get']);
    finishCancel(savedOperation({status: 'CANCELLED', jobs: []})); await cancellation;
    assert.equal(f.nodes('copilotRun').disabled, false);
    assert.equal(f.nodes('copilotCancel').disabled, true);
    await f.nodes('copilotRun').fire('click');
    assert.equal(f.requests.filter(request => request.kind === 'start').length, 1,
      'Settled cancellation must release the ordinary new-run action');
  });
}

test('a rejected cancel followed by authoritative running status releases only the cancel and explicit recovery actions', async () => {
  const f = requirementFixture(); await f.initialize();
  f.cancelWith(Object.assign(new Error('HTTP 409: cancellation rejected'), {status: 409}));
  f.observe(savedOperation());
  await f.nodes('copilotCancel').fire('click');
  assert.equal(f.nodes('copilotOperation').getAttribute('data-operation-status'), 'RUNNING');
  assert.equal(f.nodes('copilotRun').disabled, true);
  assert.equal(f.nodes('copilotCancel').disabled, false);
  f.nodes('copilotRecovery').open = true; await f.nodes('copilotRecovery').fire('toggle');
  assert.equal(f.nodes('copilotResume').disabled, false);
  assert.equal(f.nodes('copilotError').textContent, 'HTTP 409: cancellation rejected');
  assert.deepEqual(f.requests.map(request => request.kind), ['cancel', 'get']);
});

test('an uncertain cancellation cannot unlock mutation controls until terminal status can be observed', async () => {
  const f = requirementFixture(); await f.initialize();
  f.cancelWith(Object.assign(new Error('HTTP 502: cancellation response lost'), {status: 502}));
  f.observe(Object.assign(new Error('HTTP 503: status unavailable'), {status: 503}));
  await f.nodes('copilotCancel').fire('click');
  assert.equal(f.nodes('copilotOperation').getAttribute('data-operation-status'), 'RECONNECTING');
  assert.equal(f.nodes('copilotRun').disabled, true);
  assert.equal(f.nodes('copilotCancel').disabled, true);
  await f.poll(savedOperation({status: 'CANCELLED', jobs: []}));
  assert.equal(f.nodes('copilotRun').disabled, false);
  assert.equal(f.nodes('copilotOperation').getAttribute('data-operation-status'), 'CANCELLED');
});

test('an already rendered partial-pass continuation cannot bypass the uncertain mutation lock', async () => {
  const operation = savedOperation({status: 'PARTIAL', selectedSnapshotId: 'partial-snapshot',
    verificationPasses: 1, completedPasses: 1});
  operation.jobs[0].status = operation.jobs[0].items[0].status = 'PARTIAL';
  operation.jobs[0].items[0].snapshotId = 'partial-snapshot';
  const f = requirementFixture({operation, continuation: {available: true, snapshotId: 'partial-snapshot',
    continuationVersion: 7, state: 'PARTIAL'}});
  await f.initialize(); await new Promise(resolve => setImmediate(resolve));
  const button = f.nodes('copilotContinuationActions').querySelectorAll('button')[0];
  assert.ok(button); assert.equal(button.disabled, false);
  f.nodes('copilotRecovery').open = true; await f.nodes('copilotRecovery').fire('toggle');
  f.resumeWith(new Error('Recovery response lost')); f.observe(new Error('Status unavailable'));
  await f.nodes('copilotResume').fire('click');
  assert.equal(button.disabled, true);
  await button.fire('click');
  assert.equal(f.requests.filter(request => request.kind === 'continue').length, 0);
  await f.poll(operation); await new Promise(resolve => setImmediate(resolve));
  assert.equal(f.nodes('copilotContinuationActions').querySelectorAll('button')[0].disabled, false);
});
