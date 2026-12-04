(function () {
    'use strict';
    const reasons = {
        WHOLE_SOURCE_CHANGED: ['Der Anforderungstext hat sich geändert. Sämtliche Modellurteile müssen neu bewertet werden, auch bei unveränderten Passagen.',
            'The requirement text changed. All model judgments need reassessment, including those quoted against unchanged passages.'],
        NO_SOURCE_SNAPSHOT: ['Für diesen Vergleich wurde kein Analysebeleg gewählt.', 'No analysis snapshot was selected for this comparison.'],
        SOURCE_INCOMPLETE: ['Die ursprüngliche Analyse enthält unvollständige Arbeit.', 'The original analysis contains incomplete work.'],
        TARGET_NOT_CURRENT: ['Die Zielversion ist historisch.', 'The target version is historical.'],
        CONTEXT_UNRECORDED: ['Der vollständige Ausführungskontext ist nicht nachgewiesen.', 'The full execution context was not recorded.'],
        PROJECT_MODEL_CHANGED: ['Projektmodell, Katalogbindung oder Scope unterscheiden sich.', 'Project model, catalogue binding or scope changed.'],
        ANALYSIS_OPTIONS_CHANGED: ['Sprache, Scope, Grenzen oder Darstellungsoptionen unterscheiden sich.', 'Language, scope, limits or display settings changed.'],
        CANDIDATE_BASIS_UNVERIFIED: ['Die aktuelle Kandidatenauswahl ist ohne erneute Suche nicht belegt.', 'The current candidate set cannot be verified without a new search.'],
        CANDIDATES_CHANGED: ['Kandidaten, Verfahren, Fokus oder Ablehnungen unterscheiden sich.', 'Candidate selection, strategy, focus or rejections changed.'],
        PROVIDER_CHANGED: ['Anbieter, Bindung oder Modellrevision unterscheiden sich.', 'Provider, binding or model revision changed.'],
        MODEL_REVISION_UNAVAILABLE: ['Die unveränderliche Modellrevision ist nicht belegt.', 'An immutable model revision is unavailable.'],
        DECISION_BASIS_CHANGED: ['Entscheidungen, Ablehnungen, Eigentümer, Einstellungen oder Anwendungsrevision unterscheiden sich.', 'Decisions, rejections, ownership, settings or application revision changed.'],
        PROCEDURE_CHANGED: ['Der vollständige Ausführungsauftrag hat sich geändert.', 'The complete execution procedure changed.'],
        CATALOGUE_CHANGED: ['Die Kataloginhalte unterscheiden sich.', 'Catalogue content changed.'],
        PROMPT_POLICY_CHANGED: ['Prompts oder Bewertungsregeln unterscheiden sich.', 'Prompts or assessment policies changed.'],
        SOURCE_EVIDENCE_CHANGED: ['Snapshot und abgeschlossener Ausführungsbeleg unterscheiden sich.', 'Snapshot and completed execution evidence differ.'],
        REUSABLE: ['Volltext und Ausführungskontext stimmen überein. Die ursprüngliche Analyse kann wiederverwendet werden.',
            'The whole text and execution context match. The original analysis can be reused.']
    };
    function renderDuties(area, review, view) {
        const de = view.locale === 'de';
        const label = (german, english) => de ? german : english;
        const escape = view.escape;
        const kinds = {FUNCTION:label('Funktion','Function'), PROHIBITION:label('Verbot','Prohibition'),
            QUALITY:label('Qualitätsziel','Quality target'), CONSTRAINT:label('Bedingung','Constraint'),
            BACKGROUND:label('Hintergrund','Background')};
        const outcomes = {SOURCE_LIMIT:label('Der Text überschreitet den Umfang der lokalen Passagenprüfung.','This text exceeds the local passage review limit.'),
            MODEL_BINDING_UNRESOLVED:label('Die Projektmodell- oder Katalogbindung ist unvollständig.','The project model or catalogue binding is incomplete.'),
            MODEL_UNAVAILABLE:label('Das lokale Sprachmodell für Passagen ist nicht verfügbar.','The local passage embedding model is unavailable.'),
            MODEL_CHANGED:label('Das lokale Modell hat sich während der Prüfung geändert.','The local model changed during review.')};
        const actions = {SOURCE_ONLY:label('Belege der Quellversion','Evidence for the source version'),
            SOURCE_DEPENDENCY_CHANGED:label('Zugrunde liegende Passage geändert','Underlying passage changed'),
            SOURCE_DEPENDENCY_AMBIGUOUS:label('Zuordnung zur Quelle mehrdeutig','Source dependency ambiguous'),
            RECHECK_WHOLE_SOURCE:label('Im geänderten Gesamttext erneut prüfen','Review again against the edited requirement')};
        const note = review.wholeSourceChanged ? '<p>' + label('Die fachliche Geltung jeder Pflicht ist für den vollständigen Zieltext neu zu prüfen.',
            'Each duty needs review against the complete target text, including new conditions and exceptions.') + '</p>' : '';
        let html = '<h4 class="h6">' + label('Pflichten der Zielversion prüfen','Review target-version duties') + '</h4>';
        if (review.status === 'CANDIDATES') {
            html += '<p>' + label('Neu bewertete Passagen','Newly evaluated passages') + ' ' + review.evaluatedPassages
                + ' · ' + label('Wiederverwendete lokale Bewertungen','Reused local interpretations') + ' ' + review.reusedPassages + '</p>'
                + note + '<p>' + label('Vorgeschlagene Lesarten, nach Textähnlichkeit geordnet','Suggested interpretations, ranked by textual similarity') + '</p><ul>'
                + review.rows.map(row => '<li><strong>' + label('Passage','Passage') + ' ' + (row.passage + 1) + '</strong> · '
                    + escape(kinds[row.first]) + ' / ' + escape(kinds[row.second]) + ' · ' + escape(row.span.exactText)
                    + (row.relatedChanges.length ? ' · ' + label('Mit geänderten Passagen abgleichen','Check against changed passages') + ' '
                        + row.relatedChanges.map(i => i+1).join(', ') : '') + '</li>').join('') + '</ul>';
        } else html += '<p>' + escape(outcomes[review.status] || review.status) + '</p>' + note;
        if (review.priorDuties.length) html += '<h5 class="h6">' + label('Pflichten aus dem Quellsnapshot','Duties from the source snapshot') + '</h5><ul>'
            + review.priorDuties.map(duty => '<li>' + escape(duty.quote) + ' · ' + escape(actions[duty.review] || duty.review)
                + (duty.historicalWitnesses.length ? ' · ' + label('Belegnummern im Quellsnapshot','Source snapshot witness numbers')
                    + ' ' + duty.historicalWitnesses.map(i => i+1).join(', ') : '') + '</li>').join('') + '</ul>';
        if (view.analyze) html += '<button type="button" class="btn btn-sm btn-primary" data-review-target>'
            + label('Zielversion vollständig analysieren','Analyze the complete target version') + '</button>';
        area.innerHTML = html;
    }

    function mount(panel, view) {
        const {targetVersion, previous, versions, snapshots, projectId, requirementId, api, escape} = view;
        const de = view.locale === 'de';
        const label = (german, english) => de ? german : english;
        const byVersion = new Map();
        for (const snapshot of snapshots) {
            if (!byVersion.has(snapshot.requirementVersionId)) byVersion.set(snapshot.requirementVersionId, []);
            byVersion.get(snapshot.requirementVersionId).push(snapshot);
        }
        const choices = versions.flatMap(v => [{id:v.id, name:'v' + v.versionNumber + ' · ' + label('Nur Text', 'Text only')}]
            .concat((byVersion.get(v.id) || []).map(s => ({id:v.id, snapshot:s.id,
                name:'v' + v.versionNumber + ' · ' + s.id + ' · ' + s.status}))));
        const preferred = previous?.id ?? targetVersion.id;
        let initial = choices.findIndex(c => c.id === preferred && c.snapshot);
        if (initial < 0) initial = choices.findIndex(c => c.id === preferred);
        panel.innerHTML = '<h3 class="h6 mt-3">' + label('Analysebelege vergleichen', 'Compare analysis evidence') + '</h3>'
            + '<label>' + label('Quelle', 'Source') + '<select class="form-select form-select-sm">'
            + choices.map((c,i) => '<option value="' + i + '"' + (initial === i ? ' selected' : '') + '>' + escape(c.name) + '</option>').join('')
            + '</select></label> <button class="btn btn-sm btn-outline-primary" type="button" data-compare>'
            + label('Mit v', 'Compare with v') + targetVersion.versionNumber + '</button><div aria-live="polite" class="mt-2" data-result></div>';
        const choice = panel.querySelector('select');
        const result = panel.querySelector('[data-result]');
        let generation = 0;
        function reset() { generation++; result.replaceChildren(); }
        choice.addEventListener('change', reset);
        panel.addEventListener('click', async event => {
            if (!event.target.closest('[data-compare]')) return;
            reset();
            const run = generation;
            const source = choices[Number(choice.value)];
            const current = view.captureContext();
            const options = view.options();
            const reviewedOptions = JSON.stringify(options);
            const body = {sourceVersionId:source.id, snapshotId:source.snapshot ?? null, targetVersionId:targetVersion.id, ...options};
            const valid = () => panel.isConnected && current() && generation === run
                && JSON.stringify(view.options()) === reviewedOptions;
            try {
                const report = await api.compareVersions(projectId, requirementId, body);
                if (!valid()) return;
                const reason = reasons[report.decision];
                result.innerHTML = '<p>' + escape(reason ? reason[de ? 0 : 1] : report.decision) + '</p>'
                    + (report.decision === 'WHOLE_SOURCE_CHANGED' && options.candidateReview
                        ? '<p>' + label('Beim nächsten Kandidatenlauf können Suchergebnisse für identische Passagen aus derselben Anforderung verwendet werden, solange Katalog, Suchmodell und Auswahl übereinstimmen.',
                            'The next candidate run can reuse local search results for identical passages of this requirement while the catalogue, search model and selection match.') + '</p>' : '')
                    + '<div data-passages></div><button type="button" class="btn btn-sm btn-outline-primary" data-duties>'
                    + label('Pflichten der Zielversion lokal prüfen','Review target-version duties locally') + '</button> '
                    + '<section class="mt-2" data-duty-result></section><button type="button" class="btn btn-sm btn-outline-secondary" data-json>' + label('JSON herunterladen','Download JSON') + '</button>'
                    + (report.decision === 'REUSABLE' ? ' <button type="button" class="btn btn-sm btn-primary" data-select>'
                        + label('Ursprüngliche Analyse verwenden', 'Use original analysis') + '</button>' : '');
                const area = result.querySelector('[data-passages]');
                const sides = [report.passages.previous, report.passages.target];
                let side = 0, page = 0;
                function render() {
                    const rows = sides[side];
                    area.innerHTML = '<p>' + (side ? label('Zielpassagen','Target passages') : label('Quellpassagen','Source passages'))
                        + ' (' + rows.length + ')</p><ol start="' + (page + 1) + '">' + rows.slice(page, page + 10).map(row => {
                            const state = {UNCHANGED:label('unverändert','unchanged'),CHANGED:label('geändert','changed'),AMBIGUOUS:label('mehrdeutig','ambiguous')}[row.match];
                            const witnesses = row.historicalWitnesses == null ? '' : ' · ' + label('Historische Belege','Historical witnesses') + ': ' + row.historicalWitnesses;
                            return '<li><strong>' + escape(state) + '</strong>' + (row.counterpart == null ? '' : ' ↔ ' + (row.counterpart + 1))
                                + escape(witnesses) + (row.historicalWitnesses > 0 && report.decision !== 'REUSABLE'
                                    ? ' · ' + label('Nur für die Quellversion belegt', 'Evidenced for the source version only') : '') + '<pre class="text-wrap">' + escape(row.span.exactText) + '</pre></li>';
                        }).join('') + '</ol><div class="btn-group mb-2">'
                        + '<button type="button" class="btn btn-sm btn-outline-secondary" data-side>' + (side ? label('Quelle','Source') : label('Ziel','Target')) + '</button>'
                        + '<button type="button" class="btn btn-sm btn-outline-secondary" data-prev ' + (page === 0 ? 'disabled' : '') + '>' + label('Zurück','Previous') + '</button>'
                        + '<button type="button" class="btn btn-sm btn-outline-secondary" data-next ' + (page + 10 >= rows.length ? 'disabled' : '') + '>' + label('Weiter','Next') + '</button></div>';
                }
                render();
                area.onclick = e => {
                    if (e.target.closest('[data-side]')) { side = 1 - side; page = 0; }
                    else if (e.target.closest('[data-prev]')) page = Math.max(0, page - 10);
                    else if (e.target.closest('[data-next]')) page += 10;
                    else return;
                    render();
                };
                result.onclick = async e => {
                    const button = e.target.closest('[data-json],[data-select],[data-duties],[data-review-target]');
                    if (!button) return;
                    if (!valid()) { reset(); return; }
                    button.disabled = true;
                    try {
                        const reviewed = {...body, expectedRequirementRevision:report.requirementRevision};
                        if (button.getAttribute('data-duties') !== null) {
                            const review = await api.reviewVersionDuties(projectId, requirementId, reviewed);
                            if (valid() && review.sourceVersionId === body.sourceVersionId && review.targetVersionId === body.targetVersionId
                                    && review.sourceSha256 === report.sourceSha256 && review.targetSha256 === report.targetSha256)
                                renderDuties(result.querySelector('[data-duty-result]'), review, view);
                        } else if (button.getAttribute('data-review-target') !== null) {
                            if (valid()) await view.analyze();
                        } else if (button.getAttribute('data-select') !== null) {
                            const selected = await api.selectReusableSnapshot(projectId, requirementId, reviewed);
                            if (valid()) await view.selected(selected.snapshotId);
                        } else {
                            const response = await api.exportVersionComparison(projectId, requirementId, reviewed);
                            const blob = await response.blob();
                            if (!valid()) return;
                            const url = URL.createObjectURL(blob), link = document.createElement('a');
                            link.href = url; link.download = 'version-comparison.json'; link.click();
                            setTimeout(() => URL.revokeObjectURL(url), 1000);
                        }
                    } catch (error) { if (valid()) result.textContent = error.message; }
                    finally { button.disabled = false; }
                };
            } catch (error) { if (valid()) result.textContent = error.message; }
        });
    }
    window.TaxonomyVersionComparison = {mount};
}());
