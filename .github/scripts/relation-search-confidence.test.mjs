import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import test from 'node:test';
import vm from 'node:vm';
const i18nSource = await readFile(new URL('../../taxonomy-app/src/main/resources/static/js/taxonomy-i18n.js', import.meta.url), 'utf8');
const utilsSource = await readFile(new URL('../../taxonomy-app/src/main/resources/static/js/shared/taxonomy-utils.js', import.meta.url), 'utf8');
const savedEvidenceSource = await readFile(new URL('../../taxonomy-app/src/main/resources/static/js/portfolio/saved-evidence-perspectives.js', import.meta.url), 'utf8');
const requirementEvidenceSource = await readFile(new URL('../../taxonomy-app/src/main/resources/static/js/core/taxonomy-requirement-evidence.js', import.meta.url), 'utf8');
const source = await readFile(new URL('../../taxonomy-app/src/main/resources/static/js/portfolio/requirement-detail.js', import.meta.url), 'utf8');
function harness(scoped, language = 'en') {
  const elements = new Map();
  const window = { location: { pathname: '/projects/1/requirements/2', search: '', origin: 'https://fixture.test' } };
  const document = { readyState: 'loading', documentElement: { lang: language }, addEventListener() {}, createElement() { return {}; },
    getElementById(id) {
      if (!elements.has(id)) elements.set(id, {children:[], appendChild(child) { this.children.push(child); },
        removeAttribute(name) { delete this[name]; }});
      return elements.get(id);
    } };
  document.cookie = ''; document.dispatchEvent = () => {};
  vm.runInNewContext(utilsSource, { window, document });
  // Load the real shared formatter required by the production page.
  vm.runInNewContext(i18nSource, { window, document, fetch: async () => ({ ok: true, json: async () => ({}) }), CustomEvent: class {} });
  // Expose private rendering functions in the test closure; execute their unchanged production bodies.
  const instrumented = source.replace(/\}\)\(\);\s*$/, 'window.probe = { state, renderMappings, renderRelations, renderAnalysisSummary, renderClarificationAction, renderTasks, updateWorkbenchLink }; })();');
  vm.runInNewContext(savedEvidenceSource, { window, URL });
  vm.runInNewContext(requirementEvidenceSource, { window });
  vm.runInNewContext(instrumented, { window, document, URL, URLSearchParams });
  window.probe.state.snapshotDetail = { analysis: scoped ? { relationSearchReport: {} } : {} };
  return { ...window.probe, elements };
}

test('saved snapshots separate architecture and author questions and omit catalogue refinement', () => {
  const h = harness(false, 'de');
  h.state.account = {architectureMutationAllowed:true};
  const summary = {id:'snapshot-design', requirementVersionId:1};
  const variants = [
    {nodeAssessments:{CR:[{evidenceStatus:'UNRESOLVED', question:'Which component?', questionOwner:'ARCHITECTURE'}]}},
    {analysisCoverage:{nodes:{CR:{reason:'CLARIFICATION: Which catalogue domain?', questionOwner:'ARCHITECTURE'}}}},
    {relationSearchReport:{sources:[{question:'Which dependency?', questionOwner:'ARCHITECTURE'}]}},
    {relationSearchReport:{result:{unfinished:[{reason:'UNRESOLVED', question:'Which design?', questionOwner:'ARCHITECTURE'}]}}},
    {functionalDesign:{gaps:['Passage 2: Welche Abhängigkeit?']}}
  ];
  for (const analysis of variants) {
    const buttons = h.renderClarificationAction({summary, analysis});
    assert.match(buttons, /id="snapshotArchitectureClarification"/);
    assert.match(buttons, /data-architecture-review="true"/);
    assert.match(buttons, /data-clarify-snapshot="snapshot-design"/);
    assert.doesNotMatch(buttons, /id="snapshotClarification"/);
  }
  const refinement = {relationSearchReport:{result:{unfinished:[{reason:'ENDPOINT_REFINEMENT', question:'Which catalogue endpoint?'}]}}};
  assert.equal(h.renderClarificationAction({summary, analysis:refinement}), '');
  assert.equal(h.renderClarificationAction({summary, analysis:{functionalDesign:{gaps:['Provider unavailable']}}}), '');
  const author = {analysisCoverage:{nodes:{CR:{reason:'CLARIFICATION: Which binding interface?', questionOwner:'REQUIREMENT_AUTHOR'}}}};
  const authorOnly = h.renderClarificationAction({summary, analysis:author});
  assert.match(authorOnly, /id="snapshotClarification"/);
  assert.doesNotMatch(authorOnly, /data-architecture-review/);
  const mixed = h.renderClarificationAction({summary, analysis:{...author,...variants[0]}});
  assert.match(mixed, /id="snapshotClarification"/);
  assert.match(mixed, /id="snapshotArchitectureClarification"/);
  h.state.versions = [{id:1, decisionSectionPresent:true}];
  assert.match(h.renderClarificationAction({summary, analysis:{}}), /data-clarify-snapshot/);
});
test('scoped element evidence does not display relevance-derived confidence', () => {
  const h = harness(true); h.renderMappings([{ nodeCode: 'source', directScore: 95, relevance: 0.2, confidence: 0.8 }]);
  const html = h.elements.get('mappingTable').innerHTML; assert.doesNotMatch(html, /80%/); assert.match(html, /<td>—<\/td>/);
});
test('scoped relation confidence is unavailable, not zero-percent certainty', () => {
  const h = harness(true); h.renderRelations([{ sourceCode: 'source', targetCode: 'target', relevance: 0.1, confidence: 0 }]);
  const html = h.elements.get('relationTable').innerHTML; assert.doesNotMatch(html, /<td>0%<\/td>/); assert.match(html, /<td>—<\/td>/);
});
test('saved fragment proposals have an origin but no numeric assessment or confidence', () => {
  const h = harness(false);
  h.renderMappings([{ nodeCode: 'source', mappingOrigin: 'FRAGMENT_PROPOSAL', directScore: 0, relevance: 0, confidence: 0 }]);
  h.renderRelations([{ sourceCode: 'source', targetCode: 'target', relationType: 'USES',
    relationOrigin: 'FRAGMENT_PROPOSAL', relevance: 0, confidence: 0 }]);
  for (const id of ['mappingTable', 'relationTable']) {
    const html = h.elements.get(id).innerHTML;
    assert.doesNotMatch(html, /0%/);
    assert.match(html, /fragment proposal/i);
  }
});
test('existing snapshot confidence display remains unchanged', () => {
  const h = harness(false); h.renderMappings([{ nodeCode: 'source', directScore: 95, relevance: 0.2, confidence: 0.8 }]);
  assert.match(h.elements.get('mappingTable').innerHTML, /80%/);
});

for (const language of ['en', 'de']) {
  test(`${language} saved portfolio results separate total consumption from completed relationship work`, () => {
    const h = harness(true, language);
    const report = { budget: { callsPerSlice: 256, maxTotalCalls: 4096, newCalls: 512,
      spentCalls: 4096, automatic: true }, searchExhausted: false,
      progress: { completedSearches: 28, totalSearches: 80, unresolvedSearches: 4, pendingSearches: 48 } };
    const html = h.renderAnalysisSummary({ analysis: { relationSearchReport: report } });
    assert.match(html, language === 'de' ? /Gesamtbudget.*4096.*4096/ : /Total budget.*4096.*4096/);
    assert.match(html, language === 'de' ? /Neue Prüfungen.*512/ : /New evaluations.*512/);
    assert.match(html, language === 'de' ? /28 von 80/ : /28 of 80/);
    assert.match(html, language === 'de' ? /Sucharbeit.*offen/ : /search work.*open/i);
    assert.doesNotMatch(html, /80 of 80|80 von 80/);
    assert.doesNotMatch(h.renderAnalysisSummary({ analysis: {} }), /snapshotRelationSearch/);
  });
}

for (const language of ['en', 'de']) {
  test(`${language} a saved early time stop is explained before relationship search exists`, () => {
    const h = harness(false, language);
    // Native WQW-001 run: the cooperative deadline fired during node assessment.
    const raw = 'TIME_LIMIT: analysis stopped before starting further work; completed results are retained.';
    const detail = {summary: {status: 'PARTIAL', errorMessage: raw},
      analysis: {status: 'PARTIAL', warnings: [raw]}};
    const before = JSON.stringify(detail);
    const html = h.renderAnalysisSummary(detail);
    assert.match(html, /id="snapshotAnalysisTimeLimit"/);
    assert.match(html, language === 'de' ? /Zeitgrenze erreicht/ : /Time limit reached/);
    assert.match(html, language === 'de' ? /Analyselauf ist beendet/ : /analysis run has ended/);
    assert.match(html, language === 'de' ? /gespeicherte Teilstand bleibt erhalten/ : /saved partial result is retained/);
    assert.match(html, language === 'de' ? /noch ausstehenden Bewertungen/ : /remaining assessments/);
    assert.doesNotMatch(html, /snapshotRelationSearch|Gesamtbudget|Total budget|resume|Fortsetzen|automatisch fort/i);
    assert.ok(html.includes(raw), 'Keep the original recorded diagnostic available');
    const technical = html.split('<details id="technicalSnapshotData"')[1] || '';
    assert.ok(technical.includes('&quot;errorMessage&quot;: &quot;' + raw + '&quot;'),
      'Retain the authoritative summary diagnostic even when the warning list also contains it');
    assert.equal(JSON.stringify(detail), before, 'Do not rewrite the stored result');
  });

  test(`${language} the recorded relation stop does not receive a duplicate general time-limit notice`, () => {
    const h = harness(true, language);
    const html = h.renderAnalysisSummary({summary: {status: 'PARTIAL', errorMessage: 'TIME_LIMIT'},
      analysis: {relationSearchReport: {stopReason: 'TIME_LIMIT', searchExhausted: false}}});
    assert.equal(html.split(language === 'de' ? 'Zeitgrenze erreicht' : 'Time limit reached').length - 1, 1);
    assert.doesNotMatch(html, /snapshotAnalysisTimeLimit/);
  });

  test(`${language} a general time-limit notice requires an explicit partial snapshot diagnostic`, () => {
    const h = harness(false, language);
    for (const status of [undefined, 'SUCCESS', 'FAILED', 'RUNNING', 'PARTIAL']) {
      for (const errorMessage of [undefined, null, 42, {}, 'TIME_LIMITED', 'NO_TIME_LIMIT',
        'CALL_BUDGET: TIME_LIMIT was configured', 'time_limit', 'TIME_LIMIT']) {
        if (status === 'PARTIAL' && errorMessage === 'TIME_LIMIT') continue;
        const html = h.renderAnalysisSummary({summary: {status, errorMessage}, analysis: {
          status: 'PARTIAL', warnings: ['TIME_LIMIT: a raw note alone is not the recorded stop']}});
        assert.doesNotMatch(html, /snapshotAnalysisTimeLimit|Zeitgrenze erreicht|Time limit reached/);
      }
    }
  });

  test(`${language} saved time-limit results explain the recorded stop without rewriting diagnostics or promising continuation`, () => {
    const h = harness(true, language);
    // Recorded WQW-001 S1 failure: a generic partial label, with TIME_LIMIT only in an English diagnostic.
    const raw = 'RELATION_SEARCH_PARTIAL: 837/3722 evaluation attempts; 483 unfinished search batches. '
      + '0 unassessed sources; 0 pending and 197 unresolved source/target searches. '
      + 'TIME_LIMIT: completed evidence retained; no further model evaluations.';
    for (const stopReason of ['TIME_LIMIT: completed evidence retained; no further model evaluations.',
      'TIME_LIMIT', ' TIME_LIMIT : completed evidence retained. ']) {
      const detail = {summary: {status: 'PARTIAL'}, analysis: {status: 'PARTIAL', warnings: [raw],
        relationSearchReport: {stopReason, searchExhausted: false,
          budget: {callsPerSlice: 256, maxTotalCalls: 4096, newCalls: 837, spentCalls: 1211},
          progress: {completedSearches: 77, totalSearches: 274, unresolvedSearches: 197, pendingSearches: 0}}}};
      const before = JSON.stringify(detail);
      const html = h.renderAnalysisSummary(detail);
      const section = html.match(/<section id="snapshotRelationSearch"[\s\S]*?<\/section>/)?.[0] || '';
      assert.match(section, language === 'de' ? /Zeitgrenze erreicht/ : /Time limit reached/);
      assert.match(section, language === 'de' ? /Analyselauf ist beendet/ : /analysis run has ended/);
      assert.match(section, language === 'de' ? /gespeicherte Teilstand bleibt erhalten/ : /saved partial result is retained/);
      assert.match(section, language === 'de' ? /prüfen Sie die noch offene Sucharbeit/ : /review the remaining search work/);
      assert.match(section, language === 'de' ? /77 von 274/ : /77 of 274/);
      assert.doesNotMatch(section, /resume|continue analysis|Fortsetzen|fortgesetzt|automatisch fort/i);
      assert.ok(html.includes(raw), 'The original technical diagnostic must remain available verbatim');
      assert.equal(JSON.stringify(detail), before, 'Presenting a saved result must not rewrite its evidence');
    }
  });

  test(`${language} a recorded time limit remains understandable without retained budget counters`, () => {
    const h = harness(true, language);
    const html = h.renderAnalysisSummary({analysis: {status: 'PARTIAL',
      relationSearchReport: {stopReason: 'TIME_LIMIT: no further model evaluations.', searchExhausted: false}}});
    assert.match(html, language === 'de' ? /Zeitgrenze erreicht/ : /Time limit reached/);
    assert.doesNotMatch(html, /Gesamtbudget|Total budget|NaN|undefined/);
  });

  test(`${language} partial status and other diagnostics do not invent a time-limit cause`, () => {
    const h = harness(true, language);
    for (const stopReason of [undefined, null, 42, 'TIME_LIMITED', 'TOTAL_TIME_LIMIT', 'NO_TIME_LIMIT',
      'CALL_BUDGET: TIME_LIMIT was configured', 'The field mentions TIME_LIMIT', 'time_limit']) {
      const html = h.renderAnalysisSummary({summary: {status: 'PARTIAL'}, analysis: {status: 'PARTIAL',
        warnings: ['TIME_LIMIT: mentioned only in a raw diagnostic'],
        relationSearchReport: {stopReason, searchExhausted: false,
          budget: {callsPerSlice: 256, maxTotalCalls: 4096, newCalls: 837, spentCalls: 1211}}}});
      assert.doesNotMatch(html, /Zeitgrenze erreicht|Time limit reached/);
      assert.match(html, language === 'de' ? /Sucharbeit.*offen/ : /search work.*open/i);
    }
  });
}

test('scoped mappings use raw and effective score evidence, not numeric index defaults', () => {
  const h = harness(true);
  h.state.snapshotDetail.analysis.scoreDetails = { source: { nodeCode: 'source', kind: 'PRODUCT_SUITABILITY', rawScore: 80, effectiveRelevance: 32 } };
  h.renderMappings([{ nodeCode: 'source', directScore: 32, relevance: 0.32, confidence: 0 }]);
  assert.match(h.elements.get('mappingTable').innerHTML, /<td>80%<\/td><td>32%<\/td>/);
});
test('scoped unassessed mappings never display synthetic zero scores', () => {
  const h = harness(true);
  h.state.snapshotDetail.analysis.scoreDetails = {};
  h.renderMappings([{ nodeCode: 'unassessed', directScore: 0, relevance: 0, confidence: 0 }]);
  assert.doesNotMatch(h.elements.get('mappingTable').innerHTML, /<td>0%<\/td>/);
});
test('scoped explicit zero remains a known negative assessment', () => {
  const h = harness(true);
  h.state.snapshotDetail.analysis.scoreDetails = { source: { nodeCode: 'source', kind: 'HIERARCHICAL_RELEVANCE', rawScore: 0, effectiveRelevance: 0 } };
  h.renderMappings([{ nodeCode: 'source', directScore: 85, relevance: 0.85, confidence: 0 }]);
  assert.match(h.elements.get('mappingTable').innerHTML, /<td>0%<\/td><td>0%<\/td>/);
});


for (const state of ['SKIPPED_PARTIAL', 'SKIPPED_SCOPE']) test(`portfolio ${state} reports remain unavailable instead of zero-valued successes`, () => {
  const h = harness(true);
  const html = h.renderAnalysisSummary({ analysis: { copilot: { schemaVersion: 2, state, notes: ['Coverage remains open.'] } },
    gapAnalysis: { totalGaps: 0 }, patternDetection: { patternCoverage: 0 }, recommendation: { meanRelevance: null } }).split('<details id="technicalSnapshotData"')[0];
  assert.match(html, /Coverage remains open/);
  assert.match(html, />—</);
  assert.doesNotMatch(html, /0%|id="gapResultSection"|id="patternResultSection"|id="recommendationResultSection"/);
});
test('retained portfolio reports use neutral compatibility labels and retain evidence caveats', () => {
  const h = harness(true);
  const copilot = { schemaVersion: 2, state: 'COMPLETED', gaps: { profileId: 'compatibility', profileVersion: '1.0.0', judgments: [], evidenceCompleteness: 'INCOMPLETE' },
    patterns: { patternCoverage: 0 }, recommendation: { meanRelevance: 85, matchedElements: [{ nodeCode: 'fixture' }], acceptedElements: [] },
    notes: ['Search policy does not prove completeness.'] };
  const html = h.renderAnalysisSummary({ analysis: { copilot } }).split('<details id="technicalSnapshotData"')[0];
  assert.match(html, /Obligation assessment/); assert.match(html, /Mean relevance/);
  assert.match(html, /Assessment matches/); assert.match(html, /Search policy does not prove completeness/);
  assert.doesNotMatch(html, /Open gaps|Confirmed elements/);
});
test('retained element evidence stays available in closed details without invented relation proposals', () => {
  const h = harness(true);
  const caveat = 'Candidate ranking and mean relevance use only retained effective relevance scores.';
  const copilot = { schemaVersion: 2, state: 'COMPLETED',
    gaps: { profileId: 'compatibility', profileVersion: '1.0.0', judgments: [],
      evidenceAuthority: 'RETAINED_ANALYSIS', evidenceCompleteness: 'INCOMPLETE' },
    patterns: {}, recommendation: { meanRelevance: 72.5,
      matchedElements: [{ nodeCode: 'CP-RETAINED', title: 'Retained capability', taxonomyRoot: 'CP', score: 85, reasoning: 'Retained assessment reason.' }],
      acceptedElements: [],
      proposedElements: [{ nodeCode: 'CR-RETAINED', title: 'Retained service candidate', taxonomyRoot: 'CR', score: 60, reasoning: 'Retained assessment reason.' }],
      suggestedRelations: [], reasoning: [caveat] },
    notes: ['Search policy does not prove completeness.'] };
  const html = h.renderAnalysisSummary({ analysis: { copilot } }).split('<details id="technicalSnapshotData"')[0];
  const details = [...html.matchAll(/<details\b([^>]*)>([\s\S]*?)<\/details>/g)]
    .filter(match => /\bportfolio-finding-details\b/.test(match[1]));
  assert.equal(details.length, 2, 'Both nonempty retained element groups must expose closed evidence details');
  for (const [label, code, title] of [
    ['Assessment matches', 'CP-RETAINED', 'Retained capability'],
    ['Proposed elements', 'CR-RETAINED', 'Retained service candidate']
  ]) {
    const detail = details.find(match => match[2].includes(label));
    assert.ok(detail, `Missing evidence details for ${label}`);
    assert.doesNotMatch(detail[1], /(?:^|\s)open(?:\s|=|$)/);
    assert.match(detail[2], new RegExp(`<summary[^>]*>${label}(?:\\s|<)`));
    assert.ok(detail[2].includes(`<td>${code}</td>`));
    assert.ok(detail[2].includes(title));
  }
  assert.match(html, /<h4[^>]*>Elements in the selected model<\/h4><p[^>]*>—<\/p>/);
  assert.match(html, /Recorded evidence scope: RETAINED_ANALYSIS · INCOMPLETE/);
  assert.ok(html.includes(caveat));
  assert.match(html, /No obligations were evaluated; this is not a completeness claim\./);
  assert.match(html, /Search policy does not prove completeness\./);
  assert.doesNotMatch(html, /Open compatibility checks|Confirmed elements/);
});
test('empty retained element groups remain unavailable without fabricated evidence details', () => {
  const h = harness(true);
  const copilot = { schemaVersion: 2, state: 'COMPLETED', gaps: {}, patterns: {},
    recommendation: { matchedElements: [], acceptedElements: [], proposedElements: [], suggestedRelations: [] } };
  const html = h.renderAnalysisSummary({ analysis: { copilot } }).split('<details id="technicalSnapshotData"')[0];
  assert.doesNotMatch(html, /portfolio-finding-details/);
  for (const label of ['Assessment matches', 'Elements in the selected model', 'Proposed elements']) {
    assert.match(html, new RegExp(`<h4[^>]*>${label}</h4><p[^>]*>—</p>`));
  }
});
test('portfolio patterns preserve concrete evidence, conditional applicability and incomplete chains', () => {
  const h = harness(true);
  const copilot = { schemaVersion: 2, state: 'PARTIAL', gaps: {}, recommendation: {}, notes: [], patterns: { patternCoverage: 0,
    incompletePatterns: [{ patternName: 'Retained chain', completeness: 75, expectedSteps: ['BP REALIZES CP'],
      presentSteps: ['BP-fixture REALIZES CP-fixture [when approved]'], missingSteps: ['Applicability needs review.'] }] } };
  const html = h.renderAnalysisSummary({ analysis: { copilot } }).split('<details id="technicalSnapshotData"')[0];
  assert.match(html, /BP-fixture REALIZES CP-fixture \[when approved\]/);
  assert.match(html, /Applicability needs review/);
  assert.doesNotMatch(html, /is-missing[^>]*>[^<]*<span[^>]*>○<\/span>BP REALIZES CP/);
});

function retainedRecommendation(recommendation, language = 'en') {
  const h = harness(true, language);
  return h.renderAnalysisSummary({ analysis: { copilot: {
    schemaVersion: 2, state: 'COMPLETED',
    gaps: { profileId: 'compatibility', profileVersion: '1.0.0', judgments: [] },
    patterns: {}, recommendation, notes: ['Only retained evidence is available.']
  } }, recommendation: { matchedElements: [{ nodeCode: 'unrelated-current-candidate' }] } })
    .split('<details id="technicalSnapshotData"')[0];
}

function recommendationDetails(html) {
  return [...html.matchAll(/<details\b([^>]*)class="portfolio-finding-details"([^>]*)>([\s\S]*?)<\/details>/g)]
    .map(match => ({ attributes: match[1] + match[2], html: match[3] }));
}

for (const language of ['en', 'de']) test(`${language} retained recommendation categories expose their actual evidence in closed details`, () => {
  const categories = [
    { nodeCode: 'CR-assessed', title: 'Retained service', taxonomyRoot: 'CR', score: 90,
      reasoning: 'Retained assessment reason: recorded relevance.' },
    { nodeCode: 'model-system', title: 'Selected system', taxonomyRoot: 'SY', score: 0,
      reasoning: 'Member of canonical model at ' + 'a'.repeat(40) },
    { nodeCode: 'BP-candidate', title: 'Retained process', taxonomyRoot: 'BP', score: 60,
      reasoning: 'Retained assessment reason: review this candidate.' }
  ];
  const recommendation = { matchedElements: [categories[0]], acceptedElements: [categories[1]],
    proposedElements: [categories[2]], suggestedRelations: [], meanRelevance: 75 };
  const original = JSON.stringify(recommendation);
  const html = retainedRecommendation(recommendation, language);
  const details = recommendationDetails(html);
  assert.equal(details.length, 3, 'Every populated retained category needs its own bounded disclosure');
  const labels = language === 'de'
    ? ['Bewertungstreffer', 'Elemente im gewählten Modell', 'Vorgeschlagene Elemente']
    : ['Assessment matches', 'Elements in the selected model', 'Proposed elements'];
  for (let index = 0; index < categories.length; index++) {
    const detail = details[index], element = categories[index];
    assert.doesNotMatch(detail.attributes, /\bopen\b/);
    assert.ok(detail.html.includes('<summary>' + labels[index] + ' <span class="badge text-bg-secondary">1</span></summary>'));
    assert.ok(detail.html.includes('<caption class="visually-hidden">' + labels[index] + '</caption>'));
    const cells = [...detail.html.matchAll(/<td>([\s\S]*?)<\/td>/g)].map(match => match[1]);
    assert.deepEqual(cells, [element.nodeCode, element.title, element.taxonomyRoot, element.reasoning]);
    assert.deepEqual([...detail.html.matchAll(/<th scope="col">([^<]*)<\/th>/g)].map(match => match[1]),
      language === 'de' ? ['Knotencode', 'Titel', 'Taxonomiewurzel', 'Begründung']
        : ['Node code', 'Title', 'Taxonomy root', 'Reasoning']);
  }
  assert.doesNotMatch(html, /unrelated-current-candidate/);
  assert.doesNotMatch(details[1].html, /0%|confidence|Konfidenz/);
  assert.equal(JSON.stringify(recommendation), original, 'Rendering must not change retained evidence or membership');
});

test('an empty retained recommendation stays empty without adding findings or current candidates', () => {
  const html = retainedRecommendation({ matchedElements: [], acceptedElements: [], proposedElements: [], suggestedRelations: [] });
  assert.equal(recommendationDetails(html).length, 0);
  assert.match(html, /No obligations were evaluated; this is not a completeness claim/);
  assert.match(html, /Only retained evidence is available/);
  assert.doesNotMatch(html, /unrelated-current-candidate|<td>|0%/);
});

test('unavailable retained element fields stay unavailable in the disclosure', () => {
  const details = recommendationDetails(retainedRecommendation({ matchedElements: [{ nodeCode: 'CR-retained' }] }));
  assert.equal(details.length, 1);
  assert.deepEqual([...details[0].html.matchAll(/<td>([\s\S]*?)<\/td>/g)].map(match => match[1]),
    ['CR-retained', '—', '—', '—']);
  assert.doesNotMatch(details[0].html, /undefined|null|0%/);
});

test('retained recommendation identity, title, root and reasoning are escaped in real renderer output', () => {
  const details = recommendationDetails(retainedRecommendation({ matchedElements: [{
    nodeCode: '<img src=x onerror=alert(1)>', title: 'Title "quoted" & <script>bad()</script>',
    taxonomyRoot: '<svg onload=alert(1)>', reasoning: "Recorded <b>reason</b> & 'quotation'"
  }] }));
  assert.equal(details.length, 1);
  const html = details[0].html;
  for (const rawOpening of ['<img', '<script', '<svg', '<b>']) {
    assert.ok(!html.toLowerCase().includes(rawOpening), `Raw markup must not reach the rendered fragment: ${rawOpening}`);
  }
  assert.deepEqual([...html.matchAll(/<td>([\s\S]*?)<\/td>/g)].map(match => match[1]), [
    '&lt;img src=x onerror=alert(1)&gt;', 'Title &quot;quoted&quot; &amp; &lt;script&gt;bad()&lt;/script&gt;',
    '&lt;svg onload=alert(1)&gt;', 'Recorded &lt;b&gt;reason&lt;/b&gt; &amp; &#39;quotation&#39;'
  ]);
});

for (const locale of ['de', 'en']) {
  for (const [status, message] of [
    ['PARTIAL', {en:/analysis for this version is incomplete/i, de:/Analyse dieser Version ist unvollständig/}],
    ['FAILED', {en:/analysis for this version failed/i, de:/Analyse dieser Version ist fehlgeschlagen/}],
    ['CANCELLED', {en:/analysis for this version was cancelled/i, de:/Analyse dieser Version wurde abgebrochen/}],
    [undefined, {en:/result status.*could not be verified/i, de:/Ergebnisstatus.*nicht verifiziert/}],
    ['SUCCESS', {en:/analysis for the current version is not displayed/i, de:/Analyse der aktuellen Version wird nicht angezeigt/}]
  ]) {
    test(`${locale} current ${status || 'unknown'} analysis remains a task while historical evidence is displayed`, () => {
      const h = harness(false, locale);
      const current = {id:'snapshot-current', projectId:1, requirementId:2,
        requirementVersionId:2, requirementVersionNumber:2, status};
      const historical = {...current, id:'snapshot-previous', requirementVersionId:1,
        requirementVersionNumber:1, status:'SUCCESS'};
      h.state.requirement = {requirementKey:'REQ-2', ownerUsername:'Alice <reviewer>',
        currentAnalysisSnapshotId:current.id, currentVersion:{id:2, versionNumber:2, source:{}}};
      h.state.portfolio = {selectedSnapshotVersionIds:{2:2}, selectedSnapshotStatuses:{2:status},
        solutions:[{requirements:[{requirementId:2, reviewStatus:'CONFIRMED'}]}]};
      h.state.snapshots = [current, historical];
      h.state.selectedSnapshot = historical;
      h.state.snapshotDetail = {summary:historical,
        analysis:{architectureView:{includedElements:[{nodeCode:'IP-1000'}]}}};
      h.state.snapshotContext = () => true;
      h.renderTasks();
      const rows = h.elements.get('taskList').children.map(item => item.innerHTML || item.textContent);
      assert.equal(rows.length, 1);
      assert.match(rows[0], message[locale]);
      assert.match(rows[0], locale === 'de' ? /Aktuelle Version v2/ : /Current version v2/);
      assert.match(rows[0], locale === 'de' ? /Anforderungsverantwortung/ : /Requirement owner/);
      assert.match(rows[0], /Alice &lt;reviewer&gt;/);
      assert.doesNotMatch(rows[0], /Alice <reviewer>|No open decisions|keine offenen Entscheidungen/);
      assert.match(rows[0], /href="#snapshotList"[^>]*data-task-snapshot-id="snapshot-current"/);
    });
  }

  test(`${locale} an unavailable or inconsistent current result cannot produce all-clear from portfolio metadata`, () => {
    for (const variant of ['status conflict', 'version conflict', 'unavailable']) {
      const h = harness(false, locale);
      const current = {id:'snapshot-current', projectId:1, requirementId:2,
        requirementVersionId:variant === 'version conflict' ? 1 : 2,
        requirementVersionNumber:variant === 'version conflict' ? 1 : 2,
        status:variant === 'status conflict' ? 'PARTIAL' : 'SUCCESS'};
      h.state.requirement = {requirementKey:'REQ-2', currentAnalysisSnapshotId:current.id,
        currentVersion:{id:2, versionNumber:2, source:{}}};
      h.state.portfolio = {selectedSnapshotVersionIds:{2:2}, selectedSnapshotStatuses:{2:'SUCCESS'},
        solutions:[{requirements:[{requirementId:2, reviewStatus:'CONFIRMED'}]}]};
      h.state.snapshots = variant === 'unavailable' ? [] : [current];
      h.state.snapshotDetail = variant === 'version conflict' ? {summary:current,
        analysis:{architectureView:{includedElements:[{nodeCode:'IP-1000'}]}}} : null;
      h.state.snapshotContext = () => true;
      h.renderTasks();
      const rows = h.elements.get('taskList').children.map(item => item.innerHTML || item.textContent);
      assert.equal(rows.length, 1);
      assert.match(rows[0], locale === 'de' ? /nicht verifiziert|keine Analyse verifiziert/
        : /could not be verified|No analysis could be verified/);
      assert.match(rows[0], locale === 'de' ? /Nicht zugewiesen/ : /Unassigned/);
      assert.doesNotMatch(rows[0], /No open decisions|keine offenen Entscheidungen/);
      if (variant === 'unavailable') assert.doesNotMatch(rows[0], /data-task-snapshot-id/);
    }
  });

  test(`${locale} verified successful current evidence may still have no open tasks`, () => {
    const h = harness(false, locale);
    const current = {id:'snapshot-current', projectId:1, requirementId:2,
      requirementVersionId:2, requirementVersionNumber:2, status:'SUCCESS'};
    h.state.requirement = {currentAnalysisSnapshotId:current.id, currentVersion:{id:2, versionNumber:2, source:{}}};
    h.state.portfolio = {selectedSnapshotVersionIds:{2:2}, selectedSnapshotStatuses:{2:'SUCCESS'},
      solutions:[{requirements:[{requirementId:2, reviewStatus:'CONFIRMED'}]}]};
    h.state.snapshots = [current];
    h.state.selectedSnapshot = current;
    h.state.snapshotDetail = {summary:current, analysis:{architectureView:{includedElements:[{nodeCode:'IP-1000'}]}}};
    h.state.snapshotContext = () => true;
    h.renderTasks();
    const rows = h.elements.get('taskList').children.map(item => item.innerHTML || item.textContent);
    assert.equal(rows.length, 1);
    assert.match(rows[0], locale === 'de' ? /keine offenen Entscheidungen/ : /No open decisions/);
  });

  test(locale + ' an unavailable current analysis pointer stays open while viewing an authorized historical snapshot', () => {
    const historical = {id:'snapshot-previous', projectId:1, requirementId:2,
      requirementVersionId:1, requirementVersionNumber:1, status:'SUCCESS'};
    const unavailable = {id:'snapshot-current', projectId:1, requirementId:3, requirementVersionId:2};
    for (const snapshots of [[historical], [historical, unavailable]]) {
      const h = harness(false, locale);
      h.state.requirement = {currentAnalysisSnapshotId:unavailable.id, currentVersion:{id:2, versionNumber:2, source:{}}};
      h.state.portfolio = {selectedSnapshotVersionIds:{}, solutions:[{requirements:[{requirementId:2, reviewStatus:'CONFIRMED'}]}]};
      h.state.snapshots = snapshots;
      h.state.selectedSnapshot = historical;
      h.state.snapshotDetail = {summary:historical, analysis:{architectureView:{includedElements:[{nodeCode:'IP-1000'}]}}};
      h.state.snapshotContext = () => true;
      h.renderTasks();
      const [task] = h.elements.get('taskList').children;
      const content = task.innerHTML || task.textContent;
      assert.match(content, locale === 'de' ? /Aktuelle Version v2[\s\S]*keine Analyse verifiziert/
        : /Current version v2[\s\S]*No analysis could be verified/);
      assert.match(content, /href="#versionsPane"/);
    }
  });

  test(locale + ' requirement handoff follows the displayed snapshot and exposes open questions to readers', () => {
    const h = harness(false, locale);
    const summary = {id:'snapshot-previous', status:'SUCCESS', requirementVersionId:1, requirementVersionNumber:1};
    const reason = 'CLARIFICATION: Welche Behörde ruft die Alarmstufe aus?';
    const detail = {summary, analysis:{architectureView:{includedElements:[{nodeCode:'IP-1000'}]},
      analysisCoverage:{nodes:{IP:{reason}}}}};
    h.state.requirement = {currentAnalysisSnapshotId:summary.id, currentVersion:{id:2, versionNumber:2, source:{}}};
    h.state.portfolio = {selectedSnapshotVersionIds:{2:1}, solutions:[{requirements:[{requirementId:2, reviewStatus:'CONFIRMED'}]}]};
    h.state.snapshotDetail = detail;
    h.state.snapshotContext = () => true;
    h.state.account = {architectureMutationAllowed:false};
    h.updateWorkbenchLink(detail);
    const link = h.elements.get('architectureWorkbenchLink');
    assert.equal(link.hidden, false);
    assert.match(link.href, /snapshotId=snapshot-previous/);
    const questions = locale === 'de' ? /offene Fachfragen/ : /open domain questions/;
    assert.match(h.renderAnalysisSummary(detail), questions);
    assert.match(h.renderAnalysisSummary(detail), /snapshotId=snapshot-previous/);
    assert.equal(h.renderClarificationAction(detail), '');
    h.renderTasks();
    const tasks = h.elements.get('taskList').children.map(item => item.innerHTML || item.textContent).join('\n');
    assert.match(tasks, locale === 'de' ? /Aktuelle Version v2[\s\S]*noch nicht analysiert/
      : /Current version v2[\s\S]*has not been analysed/);
    assert.match(tasks, /Snapshot v1/);
    assert.match(tasks, questions);
    h.state.account.architectureMutationAllowed = true;
    assert.match(h.renderClarificationAction(detail), /data-clarify-snapshot="snapshot-previous"/);

    for (const architectureView of [undefined, null, {includedElements:[]}, {includedElements:[{nodeCode:' '}]}]) {
      const empty = {summary:{id:'snapshot-empty', status:'SUCCESS'}, analysis:{architectureView}, elementMappings:[{nodeCode:'IP-1000'}]};
      h.updateWorkbenchLink(empty);
      assert.equal(link.hidden, true);
      assert.equal(link.href, undefined);
      const html = h.renderAnalysisSummary(empty);
      assert.doesNotMatch(html, /href="[^"]*architecture\/workbench/);
      assert.match(html, locale === 'de' ? /keine belegten Architekturelemente/ : /no substantiated architecture elements/);
      assert.match(html, locale === 'de' ? /Analyseumfang, offene Fragen und den Prüffortschritt/
        : /analysis scope, outstanding questions and review progress/);
      assert.doesNotMatch(html, locale === 'de' ? /Prüfung abgeschlossen|mit aktivierter Architekturansicht/
        : /Review complete|with the architecture view enabled/);
      assert.doesNotMatch(html, questions);
    }
  });
}
