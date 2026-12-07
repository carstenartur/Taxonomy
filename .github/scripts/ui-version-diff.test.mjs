import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import { readFileSync } from 'node:fs';

const source = readFileSync(new URL('../../taxonomy-app/src/main/resources/static/js/versioning/taxonomy-context-compare.js', import.meta.url), 'utf8');
function harness() {
  const elements = new Map();
  const events = new EventTarget();
  const context = { window: new EventTarget(), document: {
    readyState: 'loading', addEventListener: events.addEventListener.bind(events), dispatchEvent: events.dispatchEvent.bind(events), getElementById: id => elements.get(id) || null
  }, TaxonomyI18n: { t: (key, ...args) => key + (args.length ? ': ' + args.join(', ') : ''), formatBranch: name => name } };
  vm.runInNewContext(readFileSync(new URL('../../taxonomy-app/src/main/resources/static/js/shared/taxonomy-utils.js', import.meta.url), 'utf8'), context);
  context.TaxonomyUtils = context.window.TaxonomyUtils;
  vm.runInNewContext(source, context);
  return { api: context.window.TaxonomyContextCompare, elements, context };
}
// Same structure and real catalogue relationship as a recorded /api/dsl/diff response.
function fixture() {
  return { totalChanges: 1, isEmpty: false,
    addedElements: 0, removedElements: 0, changedElements: 0,
    addedRelations: 0, removedRelations: 0, changedRelations: 1,
    details: { addedElements: [], removedElements: [], changedElements: [], addedRelations: [], removedRelations: [],
      changedRelations: [{ before: { status: 'accepted' }, after: { status: 'proposed' } }] },
    semanticChanges: [{ changeType: 'RELATION_STATUS_CHANGED', entityKind: 'relation', entityId: 'BP|CONSUMES|IP',
      description: "Status changed from 'accepted' to 'proposed' for BP|CONSUMES|IP", beforeValue: 'accepted', afterValue: 'proposed' }] };
}
function convert(diff, left, right) {
  const { api } = harness();
  assert.equal(typeof api.fromDocumentDiff, 'function', 'Shared comparison must accept the actual document-diff response');
  return api.fromDocumentDiff(diff, left, right);
}
test('relation-only change is rendered with both commit identities and before/after values', () => {
  const { api, elements } = harness();
  const result = convert(fixture(), { branch: 'draft', commitId: '0123456789' }, { branch: 'draft', commitId: 'abcdef0123' });
  assert.equal(result.summary.relationsChanged, 1);
  assert.equal(result.summary.elementsChanged, 0);
  assert.equal(result.changes[0].category, 'RELATION');
  assert.equal(result.changes[0].changeType, 'MODIFY');
  elements.set('results', { innerHTML: '', querySelectorAll: () => [] });
  api.renderComparison('results', result);
  const html = elements.get('results').innerHTML;
  for (const expected of ['0123456', 'abcdef0', 'data-compare-section="relations"', 'accepted', 'proposed']) assert.ok(html.includes(expected), expected);
  assert.ok(!html.slice(0, html.indexOf('data-compare-section')).includes('compare.no.differences'), 'The overall summary must not claim an empty comparison');
});
test('one reviewed reversal shows both full commits, ordered identities and immutable requirement evidence', async () => {
  const h = dialogHarness(); await open(h);
  const sourceCommit = 'a'.repeat(40), targetCommit = 'b'.repeat(40), contentHash = 'c'.repeat(64);
  const result = {
    left: {branch:'draft', commitId:sourceCommit}, right: {branch:'review', commitId:targetCommit},
    summary: {elementsAdded:0, elementsRemoved:0, elementsChanged:0, relationsAdded:1, relationsRemoved:1, relationsChanged:0},
    changes: [
      {changeType:'REMOVE', category:'RELATION', id:'existing SUPPORTS new-system', description:'Relation removed'},
      {changeType:'ADD', category:'RELATION', id:'new-system SUPPORTS existing', description:'Relation added'}
    ],
    findings: [{
      code: 'REVIEWED_RELATION_REVERSED', sourceCommit, targetCommit,
      beforeRelation: {sourceId:'existing<&>', relationType:'SUPPORTS', targetId:'new-system'},
      afterRelation: {sourceId:'new-system', relationType:'SUPPORTS', targetId:'existing<&>'},
      reviewedRequirements: [{requirementId:'requirement-21', version:7, contentHash},
        {requirementId:'requirement-26', version:2, contentHash:'d'.repeat(64)}]
    }]
  };
  h.api.doCompare();
  h.pending.shift().resolve(result);
  await flush();
  const html = h.elements.get('contextCompareResults').innerHTML;
  assert.equal((html.match(/data-compare-finding="REVIEWED_RELATION_REVERSED"/g) || []).length, 1);
  for (const value of [sourceCommit, targetCommit, 'existing&lt;&amp;&gt; — SUPPORTS → new-system',
    'new-system — SUPPORTS → existing&lt;&amp;&gt;', 'compare.findings.requirement: requirement-21, 7',
    'compare.findings.requirement: requirement-26, 2', contentHash]) {
    assert.ok(html.includes(value), value);
  }
  assert.ok(!html.includes('existing<&>'));
});
test('formatting-only branch comparisons retain the raw diff without showing a review finding', () => {
  const {api, elements} = harness();
  const sourceCommit = 'a'.repeat(40), targetCommit = 'b'.repeat(40);
  elements.set('results', {innerHTML:''});
  api.renderComparison('results', {
    left: {branch:'draft', commitId:sourceCommit}, right: {branch:'review', commitId:targetCommit},
    summary: {elementsAdded:0, elementsRemoved:0, elementsChanged:0, relationsAdded:0, relationsRemoved:0, relationsChanged:0},
    changes: [], findings: [], rawDslDiff: '-  title: "Record";\n+    title: "Record";'
  });
  const html = elements.get('results').innerHTML;
  assert.match(html, /compare\.dsl\.diff/);
  assert.ok(html.includes(sourceCommit) && html.includes(targetCommit));
  assert.doesNotMatch(html, /data-compare-finding|compare\.findings/);
});
test('zero changes require a consistent explicitly empty response', () => {
  const diff = fixture(); diff.changedRelations = 0; diff.details.changedRelations = [];
  diff.totalChanges = 0; diff.isEmpty = true; diff.semanticChanges = [];
  assert.equal(convert(diff).changes.length, 0);
});
for (const [name, corrupt] of Object.entries({
  'missing details': diff => delete diff.details,
  'missing count': diff => delete diff.addedElements,
  'negative count': diff => diff.changedRelations = -1,
  'wrong total': diff => diff.totalChanges = 0,
  'wrong empty flag': diff => diff.isEmpty = true,
  'missing detail entries': diff => diff.details.changedRelations = [],
  'semantic changes in an empty response': diff => { diff.changedRelations = 0; diff.details.changedRelations = []; diff.totalChanges = 0; diff.isEmpty = true; },
  'missing semantic entries': diff => diff.semanticChanges = [],
  'unknown category': diff => diff.semanticChanges[0].entityKind = 'made-up',
  'missing description': diff => delete diff.semanticChanges[0].description
})) test(`reject ${name}, never display an empty success`, () => {
  const { api } = harness();
  assert.equal(typeof api.fromDocumentDiff, 'function');
  const diff = fixture(); corrupt(diff); assert.throws(() => api.fromDocumentDiff(diff));
});
for (const [type, key, expected] of [['RELATION_ADDED', 'addedRelations', 'ADD'], ['RELATION_REMOVED', 'removedRelations', 'REMOVE'], ['RELATION_CONFIDENCE_CHANGED', 'changedRelations', 'MODIFY']]) {
  test(`map ${type} without reversing the direction`, () => {
    const diff = fixture(); diff.changedRelations = 0; diff.details.changedRelations = [];
    diff[key] = 1; diff.details[key] = [{}]; diff.semanticChanges[0].changeType = type;
    assert.equal(convert(diff).changes[0].changeType, expected);
  });
}
test('one changed relation may describe several changed properties', () => {
  const diff = fixture(); diff.semanticChanges.push({ ...diff.semanticChanges[0], changeType: 'RELATION_CONFIDENCE_CHANGED', beforeValue: '0', afterValue: '0.5' });
  const result = convert(diff); assert.equal(result.summary.relationsChanged, 1); assert.equal(result.changes.length, 2);
});
test('zero and empty old values remain visible and unsafe markup is escaped', () => {
  const { api, elements } = harness();
  elements.set('results', { innerHTML: '', querySelectorAll: () => [] });
  const result = convert(fixture());
  result.changes[0].beforeValue = 0; result.changes[0].afterValue = '<img src=x onerror=alert(1)>';
  api.renderComparison('results', result);
  const html = elements.get('results').innerHTML;
  assert.ok(html.includes('0 → &lt;img')); assert.ok(!html.includes('<img'));
});

function dialogHarness() {
  const h = harness();
  const pending = [];
  const listeners = new Map();
  const button = { disabled: false };
  const modal = { querySelector: () => button, addEventListener: (name, fn) => listeners.set(name, fn) };
  h.elements.set('contextCompareModal', modal);
  h.elements.set('contextCompareResults', { textContent: '', innerHTML: '', querySelectorAll: () => [] });
  for (const id of ['compareLeftBranch', 'compareRightBranch', 'compareLeftCommit', 'compareRightCommit']) {
    const events = {};
    h.elements.set(id, { value: '', tagName: id.endsWith('Branch') ? 'SELECT' : 'INPUT', disabled: false,
      replaceChildren() {}, appendChild() {}, addEventListener: (name, fn) => { events[name] = fn; }, events });
  }
  h.context.document.createElement = () => ({});
  h.context.bootstrap = { Modal: { getOrCreateInstance: () => ({ show() {} }), getInstance: () => ({ hide() {} }) } };
  const request = () => new Promise((resolve, reject) => pending.push({ resolve, reject }));
  h.context.window.TaxonomyContextApi = { listBranches: request, compare: request };
  return { ...h, pending, listeners, button };
}
const flush = () => new Promise(resolve => setImmediate(resolve));
async function open(h, context = { branch: 'draft' }) {
  const work = h.api.showDialog(context);
  h.pending.shift().resolve({ branches: ['draft', 'review'] });
  await work;
}
test('closing a comparison invalidates its outstanding response', async () => {
  const h = dialogHarness(); await open(h);
  h.api.doCompare(); const pending = h.pending.shift();
  const container = h.elements.get('contextCompareResults');
  h.listeners.get('hide.bs.modal')(); pending.resolve(convert(fixture())); await flush();
  assert.equal(container.innerHTML, '');
});
test('a repository switch retires both compare sides and any delayed result across A–B–A', async () => {
  const h = dialogHarness();
  await open(h, {branch: 'review', commitId: 'old-head'});
  const changed = selectionChanged => {
    const event = new Event('taxonomy:repository-context-changed');
    event.detail = {selectionChanged};
    h.context.document.dispatchEvent(event);
  };
  changed(false);
  h.api.doCompare();
  const active = h.pending.shift();
  changed(true);
  changed(true);
  active.resolve(convert(fixture()));
  await flush();
  h.api.doCompare();
  assert.equal(h.pending.length, 0);
  assert.equal(h.button.disabled, true);
  assert.equal(h.elements.get('contextCompareResults').innerHTML, '');
  assert.equal(h.elements.get('compareLeftCommit').value, '');
  await open(h, {branch: 'draft', commitId: 'fresh-head'});
  assert.equal(h.elements.get('compareLeftCommit').value, 'fresh-head');
  assert.equal(h.button.disabled, false);
});
test('changing a side invalidates the outstanding comparison', async () => {
  const h = dialogHarness(); await open(h); h.api.doCompare();
  const pending = h.pending.shift(); h.elements.get('compareRightCommit').events.input();
  const container = h.elements.get('contextCompareResults'); const current = container.innerHTML;
  pending.resolve(convert(fixture())); await flush(); assert.equal(container.innerHTML, current);
});
test('a newer dialog prevents an old branch response from selecting its sides', async () => {
  const h = dialogHarness();
  const old = h.api.showDialog({ branch: 'draft' }); const first = h.pending.shift();
  const next = h.api.showDialog({ branch: 'review', commitId: 'review-head' }); const second = h.pending.shift();
  second.resolve({ branches: ['draft', 'review'] }); await next;
  first.resolve({ branches: ['draft'] }); await old;
  assert.equal(h.elements.get('compareLeftBranch').value, 'review');
  assert.equal(h.elements.get('compareLeftCommit').value, 'review-head');
});
test('failed branches disable Compare and cannot run with a stale selection', async () => {
  const h = dialogHarness(); const work = h.api.showDialog({ branch: 'draft' });
  h.pending.shift().reject(new Error('HTTP 503')); await work;
  h.api.doCompare(); assert.equal(h.pending.length, 0); assert.equal(h.button.disabled, true);
  assert.match(h.elements.get('contextCompareResults').innerHTML, /compare.failed/);
});
test('branch loading disables editable sides until the new choices are authoritative', async () => {
  const h = dialogHarness(); const work = h.api.showDialog({ branch: 'draft' });
  for (const id of ['compareLeftBranch', 'compareRightBranch', 'compareLeftCommit', 'compareRightCommit']) {
    assert.equal(h.elements.get(id).disabled, true, id);
  }
  h.pending.shift().resolve({ branches: ['draft'] }); await work;
  assert.equal(h.elements.get('compareLeftCommit').disabled, false);
});

test('relation-only comparison does not bury its changes under three empty element cards', () => {
  const { api, elements } = harness();
  elements.set('results', { innerHTML: '', querySelectorAll: () => [] });
  api.renderComparison('results', convert(fixture()));
  const html = elements.get('results').innerHTML;
  assert.ok(!html.includes('compare.column.added'), 'Empty element columns must not precede the actual relationship change');
  assert.ok(html.includes('compare.filter.elements'), 'Keep an explicit compact no-element-changes message');
});

for (const type of ['UNKNOWN_ADDED', 'RELATION_WHATEVER', '', 'ELEMENT_ADDED']) test(`reject unknown or wrong-kind semantic change ${type}`, () => {
  const { api } = harness(); const diff = fixture(); diff.semanticChanges[0].changeType = type;
  assert.throws(() => api.fromDocumentDiff(diff));
});
test('all Java SemanticChangeType values are accepted for their actual entity kind', () => {
  const java = readFileSync(new URL('../../taxonomy-dsl/src/main/java/com/taxonomy/dsl/diff/SemanticChangeType.java', import.meta.url), 'utf8');
  const types = [...java.matchAll(/\b((?:ELEMENT|RELATION)_[A-Z_]+)\(/g)].map(match => match[1]);
  assert.equal(types.length, 13);
  for (const type of types) {
    const diff = fixture(), kind = type.startsWith('ELEMENT_') ? 'Elements' : 'Relations';
    const action = type.endsWith('_ADDED') ? 'added' : type.endsWith('_REMOVED') ? 'removed' : 'changed';
    diff.changedRelations = 0; diff.details.changedRelations = [];
    diff[action + kind] = 1; diff.details[action + kind] = [{}];
    Object.assign(diff.semanticChanges[0], { changeType: type, entityKind: kind.toLowerCase().slice(0, -1) });
    assert.equal(convert(diff).changes.length, 1, type);
  }
});
test('actual shared escaping retains element numeric zero and boolean false evidence', () => {
  const { api, elements, context } = harness();
  assert.equal(context.TaxonomyUtils.escapeHtml(0), '', 'Exercise actual production escaping, not a friendlier test double');
  elements.set('results', { innerHTML: '' });
  const diff = convert(fixture()); diff.changes[0].category = 'ELEMENT';
  diff.changes[0].beforeValue = 0; diff.changes[0].afterValue = false;
  api.renderComparison('results', diff);
  assert.match(elements.get('results').innerHTML, /0 → false/);
});
for (const failAt of ['success', 'partial setup', 'UI assertion']) test(`QA comparison branch cleanup after ${failAt}`, async () => {
  const workflow = await import('./ui-primary-version-workflow.mjs');
  assert.equal(typeof workflow.usingComparisonBranch, 'function');
  let allocated, cleaned;
  const run = branch => { allocated = branch; if (failAt !== 'success') throw new Error(failAt); return 'done'; };
  const cleanup = branch => { cleaned = branch; };
  if (failAt === 'success') assert.equal(await workflow.usingComparisonBranch(run, cleanup), 'done');
  else await assert.rejects(workflow.usingComparisonBranch(run, cleanup), new RegExp(failAt));
  assert.match(allocated, /^qa-compare-[0-9a-f-]{36}$/);
  assert.equal(cleaned, allocated, 'Cleanup must run even before setup returned version IDs');
});
test('QA cleanup errors preserve the original assertion failure', async () => {
  const workflow = await import('./ui-primary-version-workflow.mjs');
  assert.equal(typeof workflow.usingComparisonBranch, 'function');
  await assert.rejects(workflow.usingComparisonBranch(() => { throw new Error('original assertion'); },
    () => { throw new Error('cleanup unavailable'); }), error => {
      assert.equal(error.errors.length, 2);
      assert.match(error.errors[0].message, /original assertion/);
      assert.match(error.errors[1].message, /cleanup unavailable/);
      return true;
    });
});

function reviewedVariant(remove) {
  const head = 'a'.repeat(40);
  return {
    reviewBranchDeletion: async branch => {
      const etag = '"reviewed-' + branch + '-' + head + '"';
      return Response.json({branch, head, etag}, {headers:{ETag:etag}});
    },
    deleteBranch: async (branch, etag) => {
      assert.equal(etag, '"reviewed-' + branch + '-' + head + '"');
      await remove(branch);
      return new Response(null, {status:200});
    }
  };
}

for (const failAt of ['before opening Versions', 'during branch selection', 'after branch selection']) {
  test('comparison restores only its own branch selection after failure ' + failAt, async () => {
    const {runVersionComparisonWorkflow, removeComparisonBranch} = await import('./ui-primary-version-workflow.mjs');
    const original = new Error(failAt), selected = [], refs = new Set(['release/prior']), removed = [];
    let allocated, visible = false, listed = false, active = '';
    const api = {getJson:async () => ({branches:[...refs]})};
    const variants = reviewedVariant(ref => { assert.ok(refs.delete(ref)); removed.push(ref); });
    let sourceReady = false;
    const page = {
      async waitForFunction(predicate, expectedWorkspace) {
        let workspaceId = 'previous-workspace';
        const state = {expectedWorkspace,window: {TaxonomyRoleSurface: {getContext: () => ({role: 'ADMIN'})},
          TaxonomyAnalysisSession: {state: () => ({ready: sourceReady, workspaceId})}}};
        const check = () => vm.runInNewContext('(' + predicate.toString() + ')(expectedWorkspace)', state);
        assert.equal(check(), false, 'the role is available before the model and repository context settle');
        sourceReady = true;
        assert.equal(check(), false, 'the previous workspace may already be ready');
        workspaceId = expectedWorkspace;
        assert.equal(check(), true);
      },
      async evaluate(fn, arg) {
        if (arg?.branch) {
          assert.equal(sourceReady, true, 'the first Git request needs the confirmed source after navigation');
          allocated = arg.branch; refs.add(allocated);
          if (failAt === 'before opening Versions') throw original;
          return {branch:allocated, left:'a'.repeat(40), right:'b'.repeat(40)};
        }
        if (fn === removeComparisonBranch) return fn(arg, api, variants);
        return vm.runInNewContext('('+fn.toString()+')()', {window:{TaxonomyVersions:{loadTimeline() {}}}});
      },
      locator(selector) {
        return {
          async inputValue() {return active;},
          async isVisible() {return false;},
          async getAttribute() {return 'open';},
          async click() {
            if (selector === '#applicationMenuGroups [data-page="versions"]') visible = true;
            else if (selector.includes('data-action="compare"')) throw original;
          },
          async waitFor() {
            if (selector.startsWith('#versionsBranchSelect option')) {
              assert.equal(visible, true); listed = true; active = 'release/prior';
            }
          },
          async selectOption(value) {
            selected.push(value);
            assert.ok(visible && listed && refs.has(value), 'Cannot select an absent option on a hidden or unloaded Versions page');
            active = value;
            if (value === allocated && failAt === 'during branch selection') throw original;
          }
        };
      }
    };
    await assert.rejects(runVersionComparisonWorkflow({page,role:'ADMIN',evidence:{},sourceBranch:'release/prior',workspaceId:'owned-copy'}), error => error === original);
    assert.match(allocated, /^qa-compare-[0-9a-f-]{36}$/);
    assert.deepEqual(removed, [allocated]);
    assert.deepEqual([...refs], ['release/prior']);
    assert.deepEqual(selected, failAt === 'before opening Versions' ? [] : [allocated, 'release/prior']);
    if (failAt !== 'before opening Versions') assert.equal(active, 'release/prior');
  });
}

test('reported comparison aggregate distinguishes both causes without including untrusted messages', async () => {
  const {usingComparisonBranch} = await import('./ui-primary-version-workflow.mjs');
  const first = new Error('page.evaluate: Error: HTTP 409: <html>private work</html> ?token=secret-query');
  const second = new Error('locator.selectOption: Timeout 30000ms exceeded. Authorization: Bearer secret-token');
  await assert.rejects(usingComparisonBranch(() => { throw first; }, () => { throw second; }), error => {
    assert.deepEqual(error.errors, [first, second]);
    const reported = error.stack.split('\n')[0]; // The native reporter retains the outer stack.
    assert.match(reported, /comparison[^;\n]*HTTP 409/i);
    assert.match(reported, /cleanup[^;\n]*timeout/i);
    assert.doesNotMatch(reported, /private work|<html>|secret-query|Authorization|secret-token/);
    assert.ok(reported.length < 300);
    return true;
  });
});

test('comparison evidence and a surviving QA ref retain distinct safe reasons in the outer stack', async () => {
  const {usingComparisonBranch, removeComparisonBranch} = await import('./ui-primary-version-workflow.mjs');
  const original = new Error('Real version comparison omitted <html>private relation</html>?token=secret');
  await assert.rejects(usingComparisonBranch(() => { throw original; }, branch =>
    removeComparisonBranch(branch, {getJson: async () => ({branches:[branch]})}, reviewedVariant(() => {}))), error => {
    assert.equal(error.errors[0], original);
    assert.equal(error.errors[1].message, 'QA branch cleanup was not confirmed');
    assert.equal(error.stack.split('\n')[0], 'AggregateError: comparison: incomplete comparison evidence; branch cleanup: ref still present');
    assert.doesNotMatch(error.stack, /private relation|<html>|token=secret/);
    return true;
  });
});

for (const baseline of ['element BP-1 type Process { title: "Überprüfung"; taxonomy: "BP"; }\n',
    'element BP-1 type Process {}\nrelation BP-1 CONSUMES IP-1 { status: proposed; }\n']) {
  test('relation-only comparison supplies an isolated QA relation without altering the baseline', async () => {
    const { comparisonDocuments } = await import('./ui-primary-version-workflow.mjs');
    assert.equal(typeof comparisonDocuments, 'function');
    const pair = comparisonDocuments(baseline, 'qa-compare-aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee');
    assert.ok(pair.left.startsWith(baseline)); assert.ok(pair.right.startsWith(baseline));
    assert.equal(pair.right, pair.left.replace('  status: accepted;\n}\n', '  status: proposed;\n}\n'));
    assert.match(pair.left, /type Process/); assert.match(pair.left, /type InformationProduct/);
    assert.match(pair.left, /relation QA-COMPARE-.* CONSUMES QA-COMPARE-/);
    assert.equal(pair.before, 'accepted'); assert.equal(pair.after, 'proposed');
  });
}
test('comparison fixture rejects invalid identifiers and collisions instead of rewriting an existing element', async () => {
  const { comparisonDocuments } = await import('./ui-primary-version-workflow.mjs');
  assert.equal(typeof comparisonDocuments, 'function');
  for (const branch of ['draft', 'qa-compare-evil\nrelation BP USES CR {}']) assert.throws(() => comparisonDocuments('element A type Process {}', branch));
  const branch = 'qa-compare-aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee';
  const pair = comparisonDocuments('element A type Process {}', branch);
  assert.throws(() => comparisonDocuments(pair.left, branch));
});
for (const present of [false, true]) test('comparison cleanup confirms branch absence after ' + (present ? 'created ref' : 'setup failure'), async () => {
  const { removeComparisonBranch } = await import('./ui-primary-version-workflow.mjs');
  assert.equal(typeof removeComparisonBranch, 'function');
  let exists = present, deletes = 0, reads = 0;
  const api = { getJson: async () => { reads++; return { branches: exists ? ['draft', 'qa-compare-test'] : ['draft'] }; } };
  await removeComparisonBranch('qa-compare-test', api, reviewedVariant(branch => {
    assert.equal(branch, 'qa-compare-test'); deletes++; exists = false;
  }));
  assert.equal(deletes, present ? 1 : 0); assert.equal(reads, 2);
});
test('comparison cleanup does not conceal a failed delete or invalid branch inventory', async () => {
  const { removeComparisonBranch } = await import('./ui-primary-version-workflow.mjs');
  assert.equal(typeof removeComparisonBranch, 'function');
  await assert.rejects(() => removeComparisonBranch('qa-compare-test', { getJson: async () => ({ branches: ['qa-compare-test'] }) }, reviewedVariant(() => { throw new Error('HTTP 500'); })), /HTTP 500/);
  await assert.rejects(() => removeComparisonBranch('qa-compare-test', { getJson: async () => ({ error: 'unavailable' }) }, reviewedVariant(() => {})));
});


test('comparison cleanup stops at a changed head or inconsistent review', async () => {
  const {removeComparisonBranch} = await import('./ui-primary-version-workflow.mjs');
  const name = 'qa-compare-test', api = {getJson:async () => ({branches:[name]})};
  let deletions = 0;
  const variants = reviewedVariant(() => {});
  variants.deleteBranch = async () => { deletions++; return new Response(null, {status:412}); };
  await assert.rejects(removeComparisonBranch(name, api, variants), /HTTP 412/);
  variants.reviewBranchDeletion = async () => Response.json({branch:name, head:'a'.repeat(40), etag:'different'},
    {headers:{ETag:'actual'}});
  await assert.rejects(removeComparisonBranch(name, api, variants), /Invalid comparison branch deletion preview/);
  assert.equal(deletions, 1);
});
