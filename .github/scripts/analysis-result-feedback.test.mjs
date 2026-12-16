import {readAnalysisModules, runAnalysisModules, scoringModules} from './analysis-module-fixture.mjs';
import test from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';

const resources = new URL('../../taxonomy-app/src/main/resources/', import.meta.url);
const scoring = readAnalysisModules(scoringModules);
const dictionary = {};
for (const name of ['messages.properties', 'messages_de.properties']) {
    for (const line of readFileSync(new URL('i18n/' + name, resources), 'utf8').split('\n')) {
        const entry = line.match(/^([^#!\s][^=]*)=(.*)$/);
        if (entry) dictionary[entry[1]] = entry[2].replace(/\\u([\da-f]{4})/gi,
            (_, hex) => String.fromCharCode(parseInt(hex, 16)));
    }
}
function fixture() {
    const descendants = element => [element, ...element.children.flatMap(descendants)];
    class Element {
        constructor(tag) { this.tag = tag; this.children = []; this.ownText = ''; this.open = false; }
        set textContent(value) { this.ownText = String(value); this.children = []; }
        get textContent() { return this.ownText + this.children.map(child => child.textContent).join(' '); }
        append(...children) { for (const child of children) { child.parent = this; this.children.push(child); } }
        setAttribute(name, value) { this[name] = String(value); }
        remove() { if (this.parent) this.parent.children = this.parent.children.filter(child => child !== this); }
    }
    const area = new Element('div'); area.id = 'statusArea';
    const document = {getElementById: id => descendants(area).find(element => element.id === id) || null,
        createElement: tag => new Element(tag), documentElement: {lang: 'de'}};
    const window = {TaxonomyState: {analysisProviderId: 'CURRENT_DEFAULT', analysisModelName: 'current-server-model'}};
    const context = {window, document, TaxonomyUtils: {escapeHtml: String},
        TaxonomyI18n: {t: (key, ...args) => (dictionary[key] || key).replace(/\{(\d+)\}/g, (_, n) => String(args[n] ?? ''))}};
    runAnalysisModules(scoring, context);
    return {area, document, descendants, render: result => window.TaxonomyScoring.renderAnalysisFeedback?.(result),
        explain: message => window.TaxonomyScoring.explainDiagnostic?.(message)};
}
const warning = (code, cause = 'The extracted duty must occur in the assessment quotation') =>
    `Incomplete analysis for ${code}: Failed to parse LLM response: ${cause}`;

test('feedback labels the accepted run with its recorded provider and model', () => {
    const f = fixture();
    f.render({analysisProviderId: 'DEEPSEEK', analysisModelName: 'recorded-review-model', provider: 'DeepSeek'});
    assert.match(f.area.textContent, /DEEPSEEK.*recorded-review-model/);
    assert.doesNotMatch(f.area.textContent, /CURRENT_DEFAULT|current-server-model/);
});

test('a later result without recorded identity clears the earlier model instead of guessing', () => {
    const f = fixture();
    f.render({analysisProviderId: 'DEEPSEEK', analysisModelName: 'recorded-review-model'});
    f.render({});
    assert.match(f.area.textContent, /Anbieter: Nicht aufgezeichnet.*Modell: Nicht aufgezeichnet/);
    assert.doesNotMatch(f.area.textContent, /DEEPSEEK|recorded-review-model|CURRENT_DEFAULT|current-server-model/);
});

test('only the known quotation failures are grouped while their original text and unrelated warnings remain', () => {
    const f = fixture();
    const grouped = [warning('BP'), warning('BR'), warning('BP'),
        warning('CI', 'Assessment quotation does not enclose the selected duty occurrence'),
        warning('CP', 'Assessment quotation has multiple source occurrences around the selected duty'),
        warning('CR', 'Requirement quote must occur verbatim in the original analysed text'),
        warning('CP', 'Duty fields must identify the original requirement')];
    const unrelated = ['RELATION_SEARCH_PARTIAL: Für die Beziehungsprüfung fehlt ein konkreter Beitrag.',
        warning('IP', 'Assessment quotation has another unsupported problem')];
    f.render({warnings: [...grouped, ...unrelated]});
    const summary = f.document.getElementById('analysisEvidenceWarning');
    assert.ok(summary, 'An actionable summary replaces repeated technical quotation failures');
    assert.match(summary.textContent, /BP, BR, CI, CP, CR/);
    assert.match(summary.textContent, /Belegstelle.*eindeutig.*Anforderungstext/);
    const details = f.document.getElementById('analysisEvidenceDetails');
    assert.equal(details.open, false);
    assert.deepEqual(f.descendants(details).filter(element => element.tag === 'li').map(element => element.textContent),
        grouped);
    const visibleWarnings = f.document.getElementById('analysisOtherWarnings');
    assert.deepEqual(f.descendants(visibleWarnings).filter(element => element.tag === 'li').map(element => element.textContent),
        unrelated);
});

test('recorded duty and response failures have actionable German explanations without changing the original error', () => {
    const f = fixture();
    const original = 'Failed to parse LLM response: Duty fields must identify the original requirement';
    assert.match(f.explain(original) || '', /Belegstelle.*Anforderungstext/);
    assert.doesNotMatch(f.explain(original) || '', /Duty fields|Failed to parse/);
    assert.match(f.explain('Failed to parse LLM response: Unexpected token at line 1') || '', /Antwortformat/);
    assert.match(f.explain('LLM request timed out after 120s') || '', /Zeitlimit/);
    assert.equal(f.explain('A new server failure that has not been classified'), null,
        'An unknown technical diagnosis must never be guessed');
    f.render({errorMessage: original});
    const raw = f.document.getElementById('analysisRunDiagnostic');
    assert.equal(raw.open, false);
    assert.ok(raw.textContent.includes(original), 'The retained diagnosis remains accessible verbatim');
});
