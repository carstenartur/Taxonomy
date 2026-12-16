/* Per-run progress projection and reusable native work meters. No transport or global catalogue. */
(function () {
    'use strict';

    function create({text, german, catalogue, isTerminal}) {
        function countLabel(done, total) {
            return done + text(' von ', ' of ') + total + text(' erledigt', ' complete');
        }
        function relationLabel(p) {
            return text('Relationsprüfung – Suchaufträge: ', 'Relationship search – tasks: ')
                + (p.totalSearches > 0 ? countLabel(p.completedSearches, p.totalSearches)
                    : p.step === 'FINISHED' ? text('Keine Suchaufträge erforderlich', 'No search tasks required')
                        : text('Gesamter Suchumfang noch nicht bekannt', 'Total search work not yet known'))
                + ' · ' + p.unresolvedSearches + text(' ungeklärt', ' unresolved')
                + ' · ' + p.pendingSearches + text(' offen', ' pending');
        }
        var namedTaxonomy = null, names = new Map();
        function refreshNames() {
            var roots = catalogue();
            if (roots !== namedTaxonomy) {
                namedTaxonomy = roots;
                names = new Map();
                var pending = Array.isArray(roots) ? roots.slice() : [];
                var seen = new Set();
                while (pending.length && seen.size < 100000) {
                    var item = pending.pop();
                    if (!item || typeof item !== 'object' || seen.has(item)) continue;
                    seen.add(item);
                    if (typeof item.code === 'string') names.set(item.code, item);
                    if (Array.isArray(item.children)) item.children.forEach(function (child) { pending.push(child); });
                }
            }
        }
        function nodeLabel(code) {
            if (!code) return '';
            refreshNames();
            var entry = names.get(code);
            var name = entry && (german() ? entry.nameDe || entry.name || entry.nameEn : entry.nameEn || entry.name);
            return name && name !== code ? name + ' (' + code + ')' : code;
        }
        function clusterRelationCounts(snapshot) {
            var tasks = (snapshot.cluster?.tasks || []).filter(function (task) { return task.taskType === 'RELATION_ANALYSIS'; });
            if (!tasks.length && snapshot.phase !== 'RELATIONS') return null;
            return tasks.reduce(function (total, task) {
                ['queued', 'running', 'completed', 'failed'].forEach(function (key) {
                    total[key] += Number.isSafeInteger(task[key]) && task[key] >= 0 ? task[key] : 0;
                });
                return total;
            }, { queued: 0, running: 0, completed: 0, failed: 0 });
        }
        function currentRelation(p) {
            var c = p.current;
            if (!c) return '';
            var steps = { SOURCES: ['Anforderungsbeitrag bestimmen', 'Identify requested contribution'],
                NAVIGATE: ['Hierarchie durchsuchen', 'Search hierarchy'], VERIFY: ['Relationsvorschlag prüfen', 'Verify relationship proposal'] };
            var phase = steps[p.step];
            if (c.functionalHandoff === true && p.step === 'NAVIGATE') {
                phase = ['Vorgeschlagene Übergabe untersuchen', 'Examine the proposed handoff'];
            } else if (c.functionalHandoff === true && p.step === 'VERIFY') {
                phase = ['Übergabe unabhängig prüfen', 'Independently verify the handoff'];
            }
            return nodeLabel(c.sourceId) + (c.targetRoot ? ' → ' + nodeLabel(c.targetRoot) : '')
                + (c.type ? ' · ' + c.type : '')
                + (c.direction ? ' · ' + (c.direction === 'INCOMING'
                    ? text('eingehend', 'incoming') : text('ausgehend', 'outgoing')) : '')
                + (phase ? ' · ' + text(phase[0], phase[1]) : '')
                + (p.step !== 'SOURCES' ? text(' · Tiefe ', ' · depth ') + c.depth : '');
        }
        function workSummary(snapshot) {
            var r = snapshot.relationProgress, n = snapshot.nodeProgress;
            if (r) return relationLabel(r);
            var relations = clusterRelationCounts(snapshot);
            if (relations) return text('Relationsprüfung – Suchaufträge: ', 'Relationship search – tasks: ')
                + relations.completed + text(' erledigt · ', ' complete · ')
                + relations.running + text(' aktiv · ', ' active · ')
                + relations.queued + text(' wartend · ', ' queued · ')
                + relations.failed + text(' fehlgeschlagen', ' failed');
            if (snapshot.cluster) return text('Knotenbewertung (Teiltaxonomien): ', 'Node assessment (taxonomy roots): ')
                + countLabel(snapshot.cluster.completedRoots, snapshot.cluster.totalRoots);
            return n ? text('Knotenbewertung: ', 'Node assessment: ') + countLabel(n.assessed + n.excluded, n.total) : '';
        }
        function belongsToRoot(code, root) {
            if (typeof code !== 'string') return false;
            refreshNames();
            return code === root || code.startsWith(root + '-') || names.get(code)?.taxonomyRoot === root;
        }
        function sourceRoot(r, root) {
            var current = r?.current;
            if (!current) return false;
            return (current.candidates && r.step === 'SOURCES' ? current.candidates : [current.sourceId]).some(function (id) {
                return belongsToRoot(id, root);
            });
        }

        // Every subscription starts with independent history. A relationship snapshot may
        // omit node progress, and a later call log may have already dropped an early failure.
        function createRun() {
            const order = new Map();
            let lastNodes;
            const startedTaxonomies = new Set(), failedTaxonomies = new Set(), clarificationTaxonomies = new Set();
            function assessmentState(part, snapshot, terminal) {
                var task = (snapshot.cluster?.tasks || []).find(function (entry) {
                    return entry.taskType === 'SUBTAXONOMY_ANALYSIS'
                        && (typeof entry.root === 'string' ? entry.root : entry.root?.code) === part.root;
                });
                var calls = (snapshot.calls || []).filter(function (call) { return belongsToRoot(call.node, part.root); });
                if (task?.failed > 0 || calls.some(function (call) { return call.status === 'FAILED'; })) failedTaxonomies.add(part.root);
                var rootCalls = calls.filter(function (call) { return call.node === part.root; });
                var rootCall = rootCalls[rootCalls.length - 1];
                if (rootCall?.status === 'CLARIFICATION') {
                    clarificationTaxonomies.add(part.root);
                    failedTaxonomies.delete(part.root);
                } else if (rootCall?.status === 'FAILED') {
                    clarificationTaxonomies.delete(part.root);
                }
                var active = !terminal && !snapshot.relationProgress && snapshot.phase !== 'RELATIONS' && snapshot.phase !== 'FINALIZING'
                    && (task ? task.running > 0 : calls.some(function (call) { return call.status === 'STARTED'; })
                        || belongsToRoot(snapshot.node, part.root) && snapshot.phase !== 'LLM_FAILED');
                if (active || !task && calls.length || task?.completed > 0 || task?.failed > 0) startedTaxonomies.add(part.root);
                // Durable failures outrank provisional diagnostics left by a crashed worker.
                if (task?.failed > 0) return part.assessed + part.excluded > 0 ? 'PARTIAL' : 'FAILED';
                if (part.total > 0 && part.open === 0) return part.rootPercent === 0 ? 'COMPLETED_ZERO' : 'COMPLETED';
                if (active) return 'RUNNING';
                if (failedTaxonomies.has(part.root)) return part.assessed + part.excluded > 0 ? 'PARTIAL' : 'FAILED';
                if (clarificationTaxonomies.has(part.root) && part.rootPercent == null) return 'CLARIFICATION';
                if (part.assessed + part.excluded > 0 || startedTaxonomies.has(part.root)) return 'PARTIAL';
                return 'NOT_STARTED';
            }

            return function project(snapshot) {
                if (snapshot.nodeProgress) lastNodes = snapshot.nodeProgress;
                const relations = snapshot.relationProgress;
                const terminal = isTerminal(snapshot.status);
                const result = {terminal, nodes: lastNodes, relations, rows: []};
                if (!lastNodes) return result;
                if (!order.size) {
                    for (const root of catalogue() || []) order.set(root.code, order.size);
                }
                const taxonomies = lastNodes.taxonomies || [];
                const sources = new Map((relations?.sourceTaxonomies || []).map(part => [part.root, part]));
                const sourceCountsKnown = sources.size > 0
                    || relations?.totalSources === 0 && relations.step === 'FINISHED';
                result.positive = taxonomies.length && taxonomies.every(part => Number.isSafeInteger(part.positive))
                    ? taxonomies.reduce((sum, part) => sum + part.positive, 0) : null;
                if (sourceCountsKnown) {
                    result.sourceTotals = {total: 0, completed: 0, unresolved: 0};
                    for (const part of sources.values()) {
                        result.sourceTotals.total += part.total;
                        result.sourceTotals.completed += part.completed;
                        result.sourceTotals.unresolved += part.unresolved;
                    }
                }
                for (const part of taxonomies) {
                    if (!order.has(part.root)) order.set(part.root, order.size);
                    const source = sources.get(part.root)
                        || (sourceCountsKnown ? {root: part.root, total: 0, completed: 0, unresolved: 0} : null);
                    const assessment = assessmentState(part, snapshot, terminal);
                    const active = assessment === 'RUNNING' || sourceRoot(relations, part.root);
                    result.rows.push({part, source, assessment, active});
                }
                result.rows.sort((a, b) => order.get(a.part.root) - order.get(b.part.root));
                return result;
            };
        }

        // The summary and the full meter view use the same labels and counts.
        function mount(work, {document, node, compactViewport}) {
            const project = createRun();
            function nodeCoverage(p, compact) {
                return p.assessed + (compact ? text(' bewertet · ', ' assessed · ') : text(' direkt bewertet · ', ' directly assessed · '))
                    + p.excluded + (compact ? text(' ausgeschlossen · ', ' excluded · ')
                        : text(' durch übergeordnete Entscheidung ausgeschlossen · ', ' excluded by parent decision · '))
                    + p.open + text(' offen', ' open');
            }
            function relationRemaining(p) {
                return p.unresolved + text(' ungeklärt · ', ' unresolved · ')
                    + p.pending + text(' offen', ' pending');
            }
            function taskCounts(p) {
                return p.queued + text(' wartend · ', ' queued · ')
                    + p.running + text(' aktiv · ', ' running · ')
                    + p.completed + text(' erledigt · ', ' complete · ')
                    + p.failed + text(' fehlgeschlagen', ' failed');
            }
            function percent(value) {
                return typeof value === 'number' && Number.isFinite(value) && value >= 0
                    ? value.toLocaleString(german() ? 'de-DE' : 'en-GB', { maximumSignificantDigits: 6 }) + '%' : '—';
            }
            function scoreCoverage(part) {
                return text('Nichtnull: ', 'Non-zero: ') + (Number.isSafeInteger(part.positive) ? part.positive : text('nicht aufgezeichnet', 'not recorded'))
                    + text(' · Verteilt: ', ' · Allocated: ') + percent(part.rootPercent == null ? null : part.allocatedPercent)
                    + ' / ' + percent(part.rootPercent);
            }
            function sourceCoverage(part) {
                if (part.total === 0) return text('Keine konkreten Relations-Ausgangsknoten', 'No concrete relationship source nodes');
                return part.completed + text(' von ', ' of ') + part.total + text(' Ausgangsknoten erledigt · ', ' source nodes complete · ')
                    + part.unresolved + text(' ungeklärt', ' unresolved');
            }
            function taxonomyCounts(part) {
                var list = node('dl', undefined, 'analysis-taxonomy-counts');
                list.id = 'analysis-taxonomy-counts-' + part.root;
                [[text('Gesamt', 'Total'), part.total], [text('Verarbeitet', 'Processed'), part.assessed + part.excluded],
                    [text('Nichtnull', 'Non-zero'), Number.isSafeInteger(part.positive) ? part.positive : '—'],
                    [text('Verteilt', 'Allocated'), percent(part.rootPercent == null ? null : part.allocatedPercent) + ' / ' + percent(part.rootPercent)]].forEach(function (metric, index) {
                    var field = node('div');
                    field.append(node('dt', metric[0]), node('dd', metric[1]));
                    if (index === 1) field.setAttribute('title', nodeCoverage(part));
                    if (index === 3) field.setAttribute('title', text(
                        'Bis zu Blättern bzw. Produktfamilien verteiltes Bewertungsgewicht / Gewicht der Teiltaxonomie. Produkteignungen werden nicht addiert.',
                        'Assessment weight allocated to leaves or product families / taxonomy weight. Product suitability scores are not added.'));
                    list.append(field);
                });
                return list;
            }
            function assessmentLabel(status, terminal) {
                var labels = {
                    NOT_STARTED: terminal ? ['Nicht bewertet', 'Not assessed'] : ['Noch nicht begonnen', 'Not started'],
                    RUNNING: ['Wird bewertet', 'Assessing'],
                    COMPLETED: ['Bewertung abgeschlossen', 'Assessment completed'],
                    COMPLETED_ZERO: ['Abgeschlossen · 0% Relevanz', 'Completed · 0% relevance'],
                    CLARIFICATION: ['Klärung erforderlich', 'Clarification needed'],
                    PARTIAL: ['Bewertung unvollständig', 'Incomplete assessment'],
                    FAILED: ['Bewertung fehlgeschlagen', 'Assessment failed']
                };
                return text(labels[status][0], labels[status][1]);
            }
            function colourNodeBar(bar, part, sources, relations) {
                var positive = part.positive, covered = part.assessed + part.excluded;
                var scoreKnown = Number.isSafeInteger(positive) && positive >= 0 && positive <= part.assessed;
                var sourceKnown = !relations || Boolean(sources);
                if (scoreKnown) bar.setAttribute('data-positive', positive);
                if (sourceKnown) {
                    bar.setAttribute('data-relations-completed', sources ? sources.completed : 0);
                    bar.setAttribute('data-relations-unresolved', sources ? sources.unresolved : 0);
                }
                var detail = bar.getAttribute('aria-valuetext') + ' · ' + (part.root ? scoreCoverage(part)
                    : text('Nichtnull: ', 'Non-zero: ') + (scoreKnown ? positive : text('nicht aufgezeichnet', 'not recorded')));
                if (relations) detail += ' · ' + (sources ? sourceCoverage(sources)
                    : text('Relations-Ausgangsknoten nicht aufgezeichnet', 'Relationship source nodes not recorded'));
                bar.setAttribute('aria-valuetext', detail);
                bar.setAttribute('data-score-state', scoreKnown ? 'known' : 'unknown');
                if (covered <= 0) return;
                var completed = Math.min(scoreKnown ? positive : 0, sources ? sources.completed : 0);
                var unresolved = Math.min(positive - completed, sources ? sources.unresolved : 0);
                // The current-work pointer does not say whether that source is already
                // counted as unresolved/completed. Highlight its row without counting it twice.
                var segments = scoreKnown ? [['relation-complete', completed], ['relation-open', unresolved],
                    ['positive', positive - completed - unresolved], ['zero', part.assessed - positive], ['excluded', part.excluded]]
                    : [['unknown', part.assessed], ['excluded', part.excluded]];
                var position = 0, stops = [];
                segments.forEach(function (segment) {
                    var end = position + segment[1] / covered * 100;
                    if (segment[1] > 0) stops.push('var(--analysis-segment-' + segment[0] + ') ' + position + '% ' + end + '%');
                    position = end;
                });
                // Only the covered portion is painted by the native progress element;
                // every segment therefore remains a count of catalogue nodes.
                bar.setAttribute('style', '--analysis-work-segments:linear-gradient(to right,' + stops.join(',') + ')');
            }
            function workLegend(container) {
                var legend = node('div', undefined, 'analysis-work-legend');
                legend.setAttribute('aria-label', text('Bedeutung der Balkenfarben', 'Bar colour legend'));
                legend.append(node('strong', text('Knotenbalken:', 'Node bars:')));
                [['open', 'Offen', 'Unassessed'], ['excluded', 'Ausgeschlossen', 'Excluded'], ['zero', 'Bewertet: 0', 'Assessed: 0'],
                    ['positive', 'Bewertet: > 0', 'Assessed: > 0'], ['unknown', 'Trefferzahl unbekannt', 'Positive count unknown'],
                    ['active', 'Aktueller Suchbereich (Rand)', 'Current search scope (border)'],
                    ['relation-complete', 'Relationssuche erledigt', 'Relationship search complete'],
                    ['relation-open', 'Relationssuche ungeklärt', 'Relationship search unresolved']].forEach(function (entry) {
                    var item = node('span', undefined, 'analysis-work-legend-item');
                    var swatch = node('span', undefined, 'analysis-work-swatch analysis-segment-' + entry[0]);
                    swatch.setAttribute('aria-hidden', 'true'); item.append(swatch, node('span', text(entry[1], entry[2]))); legend.append(item);
                });
                container.append(legend);
            }
            // Native progress semantics remain available independently of the visual theme.
            // An absent value means the denominator is unknown, never a fabricated 100%.
            function workMeter(container, kind, root, label, done, total, detail, empty, unknown, visibleDetail) {
                var id = 'analysisWork-' + kind + (root ? '-' + encodeURIComponent(root) : '');
                var known = Number.isSafeInteger(total) && total > 0
                    && Number.isSafeInteger(done) && done >= 0 && done <= total;
                var count = known ? countLabel(done, total) : total === 0 && empty ? empty
                    : unknown || text('Gesamtumfang noch nicht bekannt', 'Total work not yet known');
                var row = node('div', undefined, 'analysis-work-meter' + (known ? ' analysis-work-meter-known' : ''));
                var header = node('div', undefined, 'analysis-work-meter-heading');
                var caption = node('label', label, 'analysis-work-meter-label');
                caption.id = id + '-label';
                caption.setAttribute('for', id);
                header.append(caption, node('span', known && root ? done + '/' + total : count, 'analysis-work-meter-count'));
                var progress = node('progress', count, 'analysis-work-bar');
                progress.id = id;
                progress.setAttribute('data-progress-kind', kind);
                if (root) progress.setAttribute('data-taxonomy-root', root);
                progress.setAttribute('data-progress-state', known ? 'known' : total === 0 && empty ? 'empty' : 'unknown');
                if (known) {
                    progress.setAttribute('max', String(total));
                    progress.setAttribute('value', String(done));
                }
                progress.setAttribute('aria-labelledby', caption.id);
                progress.setAttribute('aria-valuetext', count + (detail ? ' · ' + detail : ''));
                row.append(header, progress);
                if (detail) row.append(node('div', visibleDetail === undefined ? detail : visibleDetail, 'analysis-work-meter-detail'));
                container.append(row);
                return { bar: progress, row: row, header: header };
            }
            var expandedTaxonomies = true;
            var taxonomyDisclosureChosen = false;
            var lastWorkSignature = null;
            function taxonomyDetails(label, parts) {
                var details = node('details'); details.id = 'analysisTaxonomyProgressDetails'; details.open = expandedTaxonomies;
                var summary = node('summary', label); summary.id = 'analysisTaxonomyProgressToggle';
                summary.addEventListener('click', function () { taxonomyDisclosureChosen = true; });
                details.append(summary, parts);
                details.addEventListener('toggle', function () { expandedTaxonomies = details.open; });
                return details;
            }

            function renderCluster(snapshot, {nodes: n, relations: r, terminal}) {
                if (!n) {
                    workMeter(work, 'cluster-nodes', '', text('Knotenbewertung (Teiltaxonomien)', 'Node assessment (taxonomy roots)'),
                        snapshot.cluster.completedRoots, snapshot.cluster.totalRoots, '', null);
                    work.append(node('div', text('Detaillierte Knotenabdeckung nicht verfügbar; angezeigt werden verteilte Auftragszustände.',
                        'Detailed node coverage unavailable; showing distributed task states.'), 'analysis-work-note'));
                }
                var relations = clusterRelationCounts(snapshot);
                if (relations && !r) {
                    workMeter(work, 'cluster-relations', '', text('Relationsprüfung – Suchaufträge', 'Relationship search – tasks'),
                        null, null, taskCounts(relations));
                    work.append(node('div', terminal ? text(
                        'Suchgesamtumfang nicht verfügbar. Auftragszustände ergeben keinen festen Suchgesamtumfang; sie zählen keine gefundenen Beziehungen.',
                        'Search totals unavailable. Task states do not establish a fixed search total; they do not count relationships found.') : text(
                        'Gezählt werden verteilte Suchaufträge, nicht gefundene Beziehungen. Weitere Suchaufträge können hinzukommen; ein Gesamtprozentwert wäre daher irreführend.',
                        'These are distributed search tasks, not relationships found. More tasks may be added; an overall percentage would therefore be misleading.'), 'analysis-work-note'));
                }
                var clusterParts = node('div', undefined, 'analysis-taxonomy-progress');
                (snapshot.cluster.tasks || []).forEach(function (task) {
                    var relation = task.taskType === 'RELATION_ANALYSIS';
                    if (relation ? r : n) return;
                    var family = relation
                        ? text('Relationsprüfung', 'Relationship search') : text('Knotenbewertung', 'Node assessment');
                    var root = typeof task.root === 'string' ? task.root : task.root?.code;
                    workMeter(clusterParts, relation ? 'cluster-relations' : 'cluster-nodes', root || 'preparation',
                        family + ' · ' + (root ? nodeLabel(root) : text('Vorbereitung', 'Preparation')), null, null, taskCounts(task));
                });
                work.append(clusterParts);
            }

            function renderNodes({nodes: n, relations: r, rows, positive, sourceTotals, terminal}) {
                var overall = workMeter(work, 'nodes', '', text('Knotenbewertung', 'Node assessment'), n.assessed + n.excluded, n.total,
                    nodeCoverage(n), text('Keine Katalogknoten vorhanden', 'No catalogue nodes available'));
                colourNodeBar(overall.bar, Object.assign({}, n, { positive: positive }), sourceTotals, r);
                var parts = node('div', undefined, 'analysis-taxonomy-progress');
                for (const {part, source, assessment, active} of rows) {
                    var name = german() ? part.nameDe || part.nameEn : part.nameEn || part.nameDe;
                    const assessmentText = assessmentLabel(assessment, terminal);
                    var meter = workMeter(parts, 'nodes', part.root, name && name !== part.root ? name + ' (' + part.root + ')' : nodeLabel(part.root),
                        part.assessed + part.excluded, part.total, nodeCoverage(part),
                        text('Keine Katalogknoten vorhanden', 'No catalogue nodes available'), null,
                        nodeCoverage(part, true) + ' · ' + scoreCoverage(part));
                    colourNodeBar(meter.bar, part, source, r);
                    meter.row.setAttribute('data-assessment-state', assessment);
                    meter.header.children[0].append(node('span', assessmentText, 'analysis-taxonomy-state'));
                    meter.bar.setAttribute('aria-valuetext', assessmentText + ' · ' + meter.bar.getAttribute('aria-valuetext'));
                    meter.row.children[2].replaceChildren(taxonomyCounts(part));
                    if (r && source) meter.row.append(node('div', sourceCoverage(source), 'analysis-work-meter-detail analysis-source-progress'));
                    if (active) meter.row.setAttribute('data-active', 'true');
                }
                work.append(taxonomyDetails(text('Fortschritt je Teiltaxonomie', 'Progress by taxonomy'), parts));
                workLegend(work);
            }

            function renderRelations(n, r) {
                var empty = r.step === 'FINISHED' ? text('Keine Suchaufträge erforderlich', 'No search tasks required') : null;
                workMeter(work, 'relations', '', text('Relationsprüfung – Suchaufträge', 'Relationship search – tasks'),
                    r.completedSearches, r.totalSearches, relationRemaining({ unresolved: r.unresolvedSearches, pending: r.pendingSearches }),
                    empty, text('Gesamter Suchumfang noch nicht bekannt', 'Total search work not yet known'));
                work.append(node('div', text('Fortschritt zählt Suchaufträge, nicht gefundene Beziehungen.',
                    'Progress counts search tasks, not relationships found.'), 'analysis-work-note'));
                work.append(node('div', r.assessedSources + text(' von ', ' of ') + r.totalSources
                    + text(' Quellknoten bewertet · ', ' source nodes assessed · ')
                    + r.verifiedRelations + text(' durch KI verifizierte Beziehungsnachweise', ' relationship evidence records verified by AI')));
                work.append(node('div', text(
                    'Mehrere Nachweise können dieselbe Beziehung belegen. Die Vorschlagsliste enthält separat gespeicherte Katalogvorschläge.',
                    'Several evidence records may support the same relationship. The proposal list contains separately saved catalogue proposals.'), 'analysis-work-note'));
                if (r.current) {
                    var current = node('div', undefined, 'analysis-current-work');
                    current.append(node('strong', text('Aktuell: ', 'Current: ')), node('span', currentRelation(r)));
                    work.append(current);
                }
                // Older runs without node coverage retain their truthful target-task
                // meters. Modern runs keep exactly one catalogue row per taxonomy.
                if (!n && r.taxonomies?.length) {
                    var targets = node('div', undefined, 'analysis-taxonomy-progress');
                    (r.taxonomies || []).forEach(function (part) {
                        workMeter(targets, 'relations', part.root, text('Ziel: ', 'Target: ') + nodeLabel(part.root),
                            part.completed, part.total, relationRemaining(part), empty,
                            text('Gesamter Suchumfang noch nicht bekannt', 'Total search work not yet known'));
                    });
                    work.append(taxonomyDetails(text('Fortschritt nach Zieltaxonomie', 'Progress by target taxonomy'), targets));
                }
                var b = r.budget;
                var hasBudget = b && [b.callsPerSlice, b.maxTotalCalls, b.newCalls, b.spentCalls]
                    .every(function (value) { return Number.isSafeInteger(value) && value >= 0; });
                work.append(node('div', hasBudget
                    ? text('Gesamtbudget der Relationssuche (letzter gespeicherter Stand): ',
                        'Total budget for relationship search (last saved state): ') + b.spentCalls + ' / ' + b.maxTotalCalls
                        + ' · ' + text('Neue Prüfungen dieses Durchlaufs: ', 'New evaluations in this execution: ') + b.newCalls
                        + ' · ' + text('Startbudget: ', 'Initial budget: ') + b.callsPerSlice
                    : text('Aufrufbudget dieses Durchlaufs: ', 'Call budget for this execution: ') + r.calls + ' / ' + r.maxCalls, 'small'));
                if (r.step === 'PAUSED') work.append(node('div', text(
                    'Relationssuche unvollständig. Offene Aufträge und Abbruchgründe bleiben im Bericht erhalten.',
                    'Relationship search incomplete. Open tasks and stop reasons remain recorded in the report.'), 'fw-bold'));
            }

            return function renderWork(snapshot) {
                var signature = JSON.stringify([snapshot.nodeProgress, snapshot.relationProgress, snapshot.cluster,
                    snapshot.phase, snapshot.status, snapshot.node,
                    (snapshot.calls || []).map(function (call) { return [call.node, call.status]; }), german()]);
                if (signature === lastWorkSignature) return;
                lastWorkSignature = signature;
                const progress = project(snapshot);
                var oldDetails = document.getElementById('analysisTaxonomyProgressDetails');
                if (oldDetails) expandedTaxonomies = oldDetails.open;
                // At strong reflow, terminal detail rows must not push the result far
                // below the overall measures. Native disclosure keeps every row available;
                // a user's explicit choice always takes precedence over this default.
                if (!taxonomyDisclosureChosen && progress.terminal && compactViewport()) {
                    expandedTaxonomies = false;
                }
                var focusedSummary = document.activeElement?.id === 'analysisTaxonomyProgressToggle';
                work.replaceChildren();
                work.setAttribute('data-run-status', snapshot.status || '');
                var outcome = { ERROR: ['Analyse fehlgeschlagen; unvollständiger Fortschritt bleibt erhalten.',
                    'Analysis failed; incomplete progress is retained.'],
                    CANCELLED: ['Analyse abgebrochen; unvollständiger Fortschritt bleibt erhalten.',
                        'Analysis cancelled; incomplete progress is retained.'],
                    PARTIAL: ['Analyse unvollständig; erledigte und offene Arbeit bleibt sichtbar.',
                        'Analysis incomplete; completed and open work remain visible.'] }[snapshot.status];
                if (outcome) work.append(node('div', text(outcome[0], outcome[1]), 'analysis-work-outcome'));
                if (snapshot.cluster) renderCluster(snapshot, progress);
                if (progress.nodes) renderNodes(progress);
                if (progress.relations) renderRelations(progress.nodes, progress.relations);
                if (focusedSummary) document.getElementById('analysisTaxonomyProgressToggle')?.focus({ preventScroll: true });
            };
        }

        return Object.freeze({workSummary, createRun, mount});
    }

    window.TaxonomyProgressWork = Object.freeze({create});
}());
