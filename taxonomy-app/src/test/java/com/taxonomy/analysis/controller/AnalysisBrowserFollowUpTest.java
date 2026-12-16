package com.taxonomy.analysis.controller;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import static org.assertj.core.api.Assertions.assertThat;

/** JUnit owns browser contracts; the pinned JS runtime only executes the real browser modules. */
class AnalysisBrowserFollowUpTest {
    @TempDir Path temporary;
    @Test void zeroOnlyEvidenceKeepsTheExportControlsAvailable() throws Exception {
        run("""
            S.currentScores = {BP: 0};
            window.TaxonomyBrowse.updateExportGroupVisibility();
            assert.equal(elements.exportGroup.style.display, '');
            S.currentScores = {};
            window.TaxonomyBrowse.updateExportGroupVisibility();
            assert.equal(elements.exportGroup.style.display, 'none');
            """);
    }
    @Test void leafRequestRetainsProviderIdAndAuthorizedOperation() throws Exception {
        run("""
            S.storedBusinessText = 'requirement';
            S.analysisProviderId = 'DEMO.TIME-TRACKING-V1.R0';
            S.analysisOperationId = '10000000-0000-4000-8000-000000000001';
            const attributes = new Map();
            const button = {textContent: 'Explain', setAttribute: (key,value) => attributes.set(key,value),
                removeAttribute: key => attributes.delete(key)};
            window.TaxonomyScoring.requestLeafJustification('BP', button);
            assert.equal(attributes.get('aria-busy'), 'true');
            assert.equal(requests.length, 1);
            const payload = JSON.parse(requests[0].options.body);
            assert.equal(payload.provider, S.analysisProviderId);
            assert.equal(payload.operationId, S.analysisOperationId);
            """);
    }
    @Test void legacyImportedReplayWithoutOperationIdentityCannotReachADefaultProvider() throws Exception {
        run("""
            S.storedBusinessText = 'requirement';
            S.lastAnalysisProvider = 'Scenario replay time-tracking-v1 R0';
            window.TaxonomyBrowse.showStatus = () => {};
            window.TaxonomyScoring.requestLeafJustification('BP', {textContent: 'Explain'});
            assert.equal(requests.length, 0);
            """);
    }
    @Test void replayedServerOperationIdentityOverridesTheNewTransportRequestId() throws Exception {
        run("""
            window.TaxonomyBrowse = {renderView() {}, showStatus() {}};
            window.TaxonomyScoring.applyAnalysisResult({scores: {BP: 0}, status: 'SUCCESS',
                analysisOperationId: 'original-admitted-operation', analysisProviderId: 'DEMO.TIME-TRACKING-V1.R0'},
                {text: 'requirement', operationId: 'new-unadmitted-request', provider: 'OPENAI', options: {recoveryManaged: true}});
            assert.equal(S.analysisOperationId, 'original-admitted-operation');
            assert.equal(S.analysisProviderId, 'DEMO.TIME-TRACKING-V1.R0');
            """);
    }
    @Test void clearingOneReportDoesNotHideTheSameSavedEvidenceInAnotherView() throws Exception {
        run("""
            const view = {relationSearchReport: {totalCalls: 1, maxCalls: 2}};
            const options = {translate: key => key, escapeHtml: String, find: () => null};
            const left = window.TaxonomyAssessmentReports.create({...options, state: {}});
            const right = window.TaxonomyAssessmentReports.create({...options, state: {}});
            left.acceptRelationSearchReport({architectureView: view, relationSearchReport: null});
            assert.equal(left.inlineReport(view), '');
            assert.match(right.inlineReport(view), /relation-search-report/);
            assert.equal(view.relationSearchReport.totalCalls, 1);
            """);
    }

    @Test void sessionDecisionsOnlyAffectTheDraftBoundToTheirView() throws Exception {
        run("""
            const originalCommand = window._applyForSession;
            function surface() {
                const draft = {}, commands = {};
                const view = window.TaxonomyAssessmentRelations.create({
                    find: () => null, browse: () => ({showStatus() {}}),
                    readRelations: () => draft.relations,
                    writeRelations: relations => { draft.relations = relations; }
                });
                view.installHypothesisCommands(commands);
                view.renderSuggestedRelations([{sourceCode: 'CP', targetCode: 'BP'}]);
                return {draft, commands};
            }
            const left = surface(), right = surface();
            left.commands._applyForSession(0);
            assert.equal(left.draft.relations[0].appliedInCurrentAnalysis, true);
            assert.equal(right.draft.relations[0].appliedInCurrentAnalysis, undefined);
            assert.equal(window._applyForSession, originalCommand);
            assert.equal(requests.length, 0);
            """);
    }

    private void run(String assertions) throws Exception {
        var script = temporary.resolve("browser.cjs");
        Files.writeString(script, """
            const fs = require('node:fs'), vm = require('node:vm'), assert = require('node:assert/strict');
            const {readAnalysisModules, scoringModules} = require(process.argv[3]);
            const canonicalFixture = require(process.argv[4]);
            const S = {}, requests = [];
            const elements = {exportGroup: {style: {}}, exportHint: {classList: {toggle() {}}}};
            const context = {window: Object.assign(new EventTarget(), {TaxonomyState: S}), console: {log() {}, error() {}},
                TaxonomyI18n: {t: v => v}, TaxonomyUtils: {escapeHtml: v => v},
                document: {addEventListener() {}, getElementById: id => elements[id] || null},
                fetch: (url, options) => {requests.push({url, options}); return new Promise(() => {});}};
            canonicalFixture.install(context, ['api/analysis-api.js']);
            vm.runInContext(fs.readFileSync(process.argv[2], 'utf8'), context);
            for (const [filename, source] of readAnalysisModules(scoringModules)) {
                vm.runInContext(source, context, {filename});
            }
            const window = context.window;
            try {
            """ + assertions + "\n} finally { canonicalFixture.dispose(); }\n");
        Path root = Path.of("..").toAbsolutePath().normalize();
        Path fixtures = root.resolve(".github/scripts");
        var log = temporary.resolve("node.log");
        var process = new ProcessBuilder(List.of(System.getProperty("taxonomy.node.executable"), script.toString(),
                root.resolve("taxonomy-app/src/main/resources/static/js/core/taxonomy-browse.js").toString(),
                fixtures.resolve("analysis-module-fixture.mjs").toString(),
                fixtures.resolve("canonical-api-fixture.cjs").toString()))
                .redirectErrorStream(true).redirectOutput(log.toFile()).start();
        try {
            assertThat(process.waitFor(30, TimeUnit.SECONDS)).as("browser checks completed").isTrue();
            assertThat(process.exitValue()).withFailMessage(Files.readString(log)).isZero();
        } finally { if (process.isAlive()) process.destroyForcibly(); }
    }
}
