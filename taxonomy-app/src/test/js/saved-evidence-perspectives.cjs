'use strict';

const {test} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

function perspectives() {
    const window = {};
    const source = path.resolve(__dirname, '../../main/resources/static/js/portfolio/saved-evidence-perspectives.js');
    vm.runInNewContext(readFileSync(source, 'utf8'), {window, URL});
    return window.TaxonomySavedEvidencePerspectives;
}

const projects = {projectId: 4, requirementId: 12};
function summary(id, createdAt, overrides = {}) {
    return {id, createdAt, ...projects, workspaceId: 'blue-team', branchName: 'draft',
        commitSha: 'a'.repeat(40), ...overrides};
}
const earlier = summary('earlier', '2026-11-17T09:00:00Z');
const selected = summary('selected', '2026-11-18T09:00:00Z');

test('open review uses typed states and keeps missing review metadata visible', () => {
    const proposed = {nodeCode: 'AP-1', reviewStatus: 'PROPOSED', directScore: 0};
    const unknown = {nodeCode: 'AP-2', directScore: 99, presenceReason: 'PROPOSED'};
    const confirmed = {nodeCode: 'AP-3', reviewStatus: 'CONFIRMED', directScore: 0};
    const rejected = {sourceCode: 'AP-1', targetCode: 'AP-2', reviewStatus: 'REJECTED'};
    const open = {sourceCode: 'AP-2', targetCode: 'AP-3', reviewStatus: 'UNREVIEWED'};
    const grouped = perspectives().reviewEvidence({elementMappings: [proposed, unknown, confirmed],
        relationMappings: [rejected, open]});
    assert.equal(grouped.openElements.length, 1);
    assert.equal(grouped.openElements[0], proposed);
    assert.equal(grouped.unknownElements.length, 1);
    assert.equal(grouped.unknownElements[0], unknown);
    assert.equal(grouped.openRelations.length, 1);
    assert.equal(grouped.openRelations[0], open);
    assert.equal(grouped.unknownRelations.length, 0);
});

test('conditional evidence retains report direction, literal conditions, and frozen source metadata', () => {
    const origin = {hypothesis: {conditions: ['only when <approved>', '  off-site.  '], preparationId: 'plan-4',
        catalogueRevision: 'frozen-revision', evidence: [{code: 'CP-9', field: 'description', quote: 'Original <text>'}]},
        applicability: [{conditionIndex: 0, disposition: 'OPEN', requirementQuote: 'a source quote'}]};
    const incoming = {type: 'USES', direction: 'INCOMING', contribution: {source: {id: 'AP-1'},
        condition: ' when offline ', quote: 'text from the requirement'}, target: {id: 'CP-9'},
        evidence: {condition: 'when no backup exists', preparedEvidence: [origin]}};
    const unknown = {type: 'READS', direction: 'OUTGOING', contribution: {source: {id: 'AP-1'}, text: 'If mentioned in prose'},
        target: {id: 'CP-4'}, evidence: {rationale: 'if mentioned in rationale'}};
    const imported = {sourceCode: 'AP-1', targetCode: 'TP-3', presenceReason: 'If ...'};
    const report = {searchExhausted: false, stopReason: 'budget', result: {edges: [incoming, unknown]}};
    const projection = perspectives().conditionalEvidence({analysis: {relationSearchReport: report}, relationMappings: [imported]});
    assert.equal(projection.report, report);
    assert.equal(projection.partial, true);
    assert.equal(projection.known.length, 1);
    const row = projection.known[0];
    assert.equal(row.sourceCode, 'CP-9');
    assert.equal(row.targetCode, 'AP-1');
    assert.equal(row.contributionCondition, ' when offline ');
    assert.equal(row.evaluationCondition, 'when no backup exists');
    assert.equal(row.prepared[0], origin);
    assert.equal(projection.unknown.length, 1);
    assert.equal(projection.unknown[0].edge, unknown);
    const revoked = perspectives().conditionalEvidence({analysis: {relationSearchReport: null,
        architectureView: {relationSearchReport: report}}, relationMappings: [imported]});
    assert.equal(revoked.report, null);
    assert.equal(revoked.known.length + revoked.unknown.length, 0);
});

test('baselines must be earlier authorized snapshots in the same requirement, workspace and branch', () => {
    const summaries = [selected, earlier, summary('later', '2026-11-19T09:00:00Z'),
        {...earlier, id: 'wrong-requirement', requirementId: 13},
        {...earlier, id: 'wrong-project', projectId: 5}, {...earlier, id: 'wrong-branch', branchName: 'other'},
        {...earlier, id: 'wrong-workspace', workspaceId: null}, {...earlier, id: 'missing-workspace', workspaceId: undefined},
        {...earlier, id: 'unknown-time', createdAt: null}, {...earlier, id: 'bad/id'}];
    const api = perspectives();
    assert.deepEqual(Array.from(api.baselines(summaries, selected, projects), row => row.id), ['earlier']);
    assert.equal(api.baselines(summaries, {...selected, id: 'not-on-list'}, projects).length, 0);
    assert.equal(api.baselines(summaries, {...selected, branchName: 'other'}, projects).length, 0);
    assert.equal(api.baselines([{...selected, workspaceId: null}, {...earlier, workspaceId: ''}],
        {...selected, workspaceId: null}, projects).length, 1);
});

test('comparison checks the authorized pair and ignores stale or mismatched responses', async () => {
    const api = perspectives();
    let current = true;
    const requests = [];
    const validDiff = {olderSnapshotId: 'earlier', newerSnapshotId: 'selected'};
    const options = {snapshots: [selected, earlier], selected, ...projects, baselineId: 'earlier',
        isCurrent: () => current, request: (...args) => {
            requests.push(args);
            return Promise.resolve(validDiff);
        }};
    assert.equal((await api.compare(options)).diff, validDiff);
    assert.deepEqual(requests, [[4, 12, 'selected', 'earlier']]);
    assert.equal(await api.compare({...options, baselineId: 'forged'}), null);
    assert.equal(requests.length, 1);
    const late = api.compare(options);
    current = false;
    assert.equal(await late, null);
    assert.equal(await api.compare(options), null);
    assert.equal(requests.length, 2);
    current = true;
    assert.equal(await api.compare({...options, request: async () => ({...validDiff, olderSnapshotId: 'elsewhere'})}), null);
});

test('affected requirements handoff pins the exact saved source and preserves the return selection', () => {
    const api = perspectives();
    const binding = {modelSource: 'WORKSPACE_REVISION', state: 'BRIEF_UNASSIGNED', semanticRevision: 8,
        repositoryId: 'architecture', workspaceScopeKey: 'blue-team', branch: 'draft', commit: selected.commitSha};
    const selection = {selected, binding, elements: ['AP-1', 'CP-9'], code: 'CP-9',
        appRoot: '/app/', returnUrl: 'https://taxonomy.example/app/projects/4/requirements/12?snapshot=selected&lang=de',
        workbenchUrl: '/app/architecture/workbench?projectId=4&snapshotId=selected&workspaceId=blue-team&branch=draft&repositoryId=architecture'};
    const url = new URL(api.affectedRequirementsUrl(selection), selection.returnUrl);
    assert.equal(url.pathname, '/app/');
    assert.equal(url.hash, '#graph');
    assert.equal(url.searchParams.get('graphNode'), 'CP-9');
    assert.equal(url.searchParams.get('graphMode'), 'enriched');
    assert.equal(url.searchParams.get('commit'), 'a'.repeat(40));
    assert.equal(url.searchParams.get('architectureSource'), 'working');
    assert.equal(url.searchParams.get('repositoryId'), 'architecture');
    assert.equal(url.searchParams.get('workspaceId'), 'blue-team');
    assert.equal(url.searchParams.get('branch'), 'draft');
    assert.equal(url.searchParams.get('lang'), 'de');
    const returned = new URL(url.searchParams.get('graphReturn'), selection.returnUrl);
    assert.equal(returned.pathname, '/app/projects/4/requirements/12');
    assert.equal(returned.searchParams.get('snapshot'), 'selected');
    assert.equal(returned.searchParams.get('element'), 'CP-9');
    assert.equal(returned.searchParams.get('repositoryId'), 'architecture');
    assert.equal(returned.hash, '#savedEvidenceQuestions');
    for (const change of [{state: 'MODEL_UNCOMMITTED'}, {state: 'CATALOGUE_UNRESOLVED'}, {state: 'UNKNOWN'},
        {commit: 'b'.repeat(40)}, {branch: 'elsewhere'}, {workspaceScopeKey: '__shared__'}, {repositoryId: 'other'}]) {
        assert.equal(api.affectedRequirementsUrl({...selection, binding: {...binding, ...change}}), null);
    }
    assert.equal(api.affectedRequirementsUrl({...selection, binding: null}), null);
    assert.equal(api.affectedRequirementsUrl({...selection, binding: {...binding, modelSource: 'GIT_CHECKPOINT'}}),
        api.affectedRequirementsUrl(selection));
    for (const overrides of [{code: ''}, {code: 'OTHER'}, {selected: {...selected, commitSha: null}},
        {selected: {...selected, branchName: 'wrong'}}, {selected: {...selected, workspaceId: 'wrong'}},
        {workbenchUrl: '/app/architecture/workbench?branch=draft&workspaceId=blue-team'}]) {
        assert.equal(api.affectedRequirementsUrl({...selection, ...overrides}), null);
    }
});

test('the empty architecture action reflects the executed scope and actual review completion', () => {
    const ui = perspectives();
    const analysis = {analysisScope:{mode:'FULL'}, architectureView:{includedElements:[]},
        relationSearchReport:{searchExhausted:true, progress:{assessedSources:48, totalSources:48, pendingSearches:0,
            unresolvedSearches:0, completedSearches:96, totalSearches:96}}};
    const detail = {analysis, summary:{status:'SUCCESS'}};
    assert.equal(ui.emptyArchitectureMessage(detail), 'emptyArchitectureReviewed');
    analysis.relationSearchReport.progress.unresolvedSearches = 1;
    assert.equal(ui.emptyArchitectureMessage(detail), 'emptyArchitectureUnresolved');
    analysis.relationSearchReport.progress.unresolvedSearches = 0;
    detail.summary.status = 'PARTIAL';
    assert.equal(ui.emptyArchitectureMessage(detail), 'emptyArchitectureUnresolved');
    analysis.analysisScope.mode = 'TAXONOMIES_ONLY';
    assert.equal(ui.emptyArchitectureMessage(detail), 'emptyArchitecture');
    assert.equal(ui.emptyArchitectureMessage({analysis:{}}), 'emptyArchitectureUnresolved');
    analysis.architectureView.includedElements.push({nodeCode:'BP-1017'});
    assert.equal(ui.emptyArchitectureMessage(detail), null);
});
