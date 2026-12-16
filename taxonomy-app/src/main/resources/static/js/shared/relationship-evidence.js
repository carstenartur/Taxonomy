/* The same evidence is available in the graph inspector and the text-only preview.
 * The caller supplies translations. The view never needs a diagram or an analysis session. */
(function () {
    'use strict';
    const previewKinds = Object.freeze({ RECORDED: 'analysis.preview.recordedLinks',
        PREPARED: 'analysis.preview.preparedLinks', REVIEWED: 'analysis.preview.reviewedLinks' });
    const statuses = { ACCEPTED: 'linkAccepted', PROPOSED: 'linkProposed', PROVISIONAL: 'linkProvisional' };

    function createElement(tagName, className, text) {
        const element = document.createElement(tagName);
        if (className) element.className = className;
        if (text !== undefined && text !== null) element.textContent = text;
        return element;
    }

    function appendDetailPair(list, label, value) {
        list.appendChild(createElement('dt', '', label));
        list.appendChild(createElement('dd', '', value === null || value === undefined || value === '' ? '—' : value));
    }

    function excerpt(value) {
        const text = String(value || '').trim().replace(/\s+/g, ' ');
        return text.length > 240 ? text.slice(0, 239) + '…' : text;
    }

    function create(t) {
        function statusLabel(status) {
            const key = statuses[String(status).toUpperCase()];
            return key ? t('analysis.preview.' + key) : status;
        }

        function previewContent(entry) {
            return entry.kind === 'PREPARED' ? window.TaxonomyContentLanguage?.preparedText?.(entry) || entry : entry;
        }

        function previewEdgeSummary(edge) {
            const reviewed = edge.previewEvidence.find(entry => entry.kind === 'REVIEWED');
            const statements = edge.previewEvidence.map(previewContent);
            const reason = reviewed?.rationale || reviewed?.contribution || statements.find(entry => entry.rationale)?.rationale;
            const status = reviewed && t(reviewed.provisional ? 'analysis.preview.reviewingLink' : 'analysis.preview.reviewedLink');
            return {reviewed, reason, text: [status, reason ? excerpt(reason) : t('analysis.preview.reason.missingRelation')]
                .filter(Boolean).join('\n')};
        }

        function previewType(edge) {
            const type = edge.relationType || edge.type;
            const key = 'mermaid.relation.' + type.toLowerCase().replaceAll('_', '.');
            const translated = t(key);
            return !translated || translated === key ? type : translated;
        }

        function render(parent, edge, heading = 'h6') {
            // Show the requirement evidence first, keeping catalogue evidence separate and intact.
            const entries = edge.previewEvidence.slice().sort((a, b) => Number(b.kind === 'REVIEWED') - Number(a.kind === 'REVIEWED'));
            entries.forEach(function (entry) {
                if (!Object.hasOwn(previewKinds, entry.kind)) return;
                const section = createElement('section', 'impact-map-preview-evidence');
                section.appendChild(createElement(heading, 'impact-map-related-title h6', t(previewKinds[entry.kind])));
                const list = createElement('dl', 'impact-map-detail-grid');
                if (entry.kind === 'PREPARED' && window.TaxonomyPreviewModel)
                    appendDetailPair(list, t('graph.evidence.provenance'), t(window.TaxonomyPreviewModel.preparedSourceKey(entry)));
                if (entry.provenance) appendDetailPair(list, t('graph.evidence.provenance'), entry.provenance);
                if (entry.causationId) appendDetailPair(list, t('graph.evidence.causation'), entry.causationId);
                const content = previewContent(entry);
                if (entry.kind === 'REVIEWED') {
                    appendDetailPair(list, t('analysis.preview.graphAssessment'),
                        t(entry.provisional ? 'analysis.preview.reviewingLink' : 'analysis.preview.reviewedLink'));
                    if (entry.rationale) appendDetailPair(list, t('impactmap.reason'), entry.rationale);
                    if (entry.necessity) appendDetailPair(list, t('workbench.ui.detail.necessity'), t('views.review.' + entry.necessity));
                    if (entry.alternativeGroup) appendDetailPair(list, t('workbench.ui.detail.alternativeGroup'), entry.alternativeGroup);
                    const addParticipant = (id, contribution, quote, condition) => {
                        if (contribution) appendDetailPair(list, id + ' · ' + t('analysis.preview.reason.contribution'), contribution);
                        if (quote) appendDetailPair(list, id + ' · ' + t('analysis.preview.reason.quote'), quote);
                        if (condition) appendDetailPair(list, id + ' · ' + t('analysis.preview.reason.condition'), condition);
                    };
                    addParticipant(entry.reviewedSource, entry.sourceContribution, entry.sourceQuote, entry.sourceCondition);
                    addParticipant(entry.reviewedTarget, entry.contribution, entry.quote, entry.condition);
                    for (const [label, value] of window.TaxonomyPreviewModel?.preparedRows?.(entry, t) || []) {
                        appendDetailPair(list, label, value);
                    }
                } else if (entry.status) {
                    appendDetailPair(list, t('graph.evidence.status'), statusLabel(entry.status));
                }
                if (entry.kind !== 'REVIEWED' || !content.rationale)
                    appendDetailPair(list, t('impactmap.reason'), content.rationale || t('analysis.preview.reason.missingRelation'));
                if (entry.kind !== 'REVIEWED' && content.condition && !content.conditions?.includes(content.condition))
                    appendDetailPair(list, t('analysis.preview.reason.condition'), content.condition);
                if (list.children.length) section.appendChild(list);
                if (entry.kind !== 'REVIEWED' && content.conditions?.length) {
                    section.appendChild(createElement('strong', 'small', t('analysis.preview.preparedConditions')));
                    const conditions = createElement('ul', 'small');
                    content.conditions.forEach(function (condition) { conditions.appendChild(createElement('li', '', condition)); });
                    section.appendChild(conditions);
                }
                (entry.evidence || []).forEach(function (evidence) {
                    const key = 'analysis.preview.evidenceField.' + evidence.field;
                    const field = t(key);
                    section.appendChild(createElement('small', 'text-body-secondary', evidence.code + ' · ' + (field === key ? evidence.field : field)));
                    section.appendChild(createElement('blockquote', 'small border-start ps-2 text-break', evidence.quote));
                });
                const publications = window.TaxonomyCataloguePublications?.list(entry);
                if (publications) section.appendChild(publications);
                parent.appendChild(section);
            });
        }

        return Object.freeze({render, statusLabel, type:previewType, summary:previewEdgeSummary});
    }

    // Key by directed relationship, not list position. Keep the summary mounted and only
    // expand the evidence for open disclosures as intermediate reviews arrive.
    function disclosures(host, {translate, label, include}) {
        const evidence = create(translate);
        const t = (key, ...args) => translate('analysis.preview.' + key, ...args);
        const rows = new Map();
        let list, previous;

        function clear() {
            rows.clear();
            previous = list = null;
            host?.replaceChildren();
        }

        function fill(row) {
            const content = row.details.open ? JSON.stringify(row.edge.previewEvidence) : null;
            if (content === row.rendered) return;
            row.rendered = content;
            const active = document.activeElement;
            const citation = active?.href && row.body.contains(active) ? active : null;
            row.body.replaceChildren();
            if (row.details.open) evidence.render(row.body, row.edge, 'h3');
            if (citation) {
                const replacement = Array.from(row.body.querySelectorAll('a')).find(link =>
                    link.href === citation.href && link.textContent === citation.textContent);
                (replacement || row.summary).focus({preventScroll:true});
            }
        }

        function newRow(edge, byCode) {
            const title = t('recordedLink', label(byCode.get(edge.sourceCode)), evidence.type(edge),
                edge.bidirectional ? '↔' : '→', label(byCode.get(edge.targetCode)));
            const item = createElement('li', 'mb-2 text-break', title);
            const status = createElement('small', 'd-block text-body-secondary');
            const details = createElement('details', 'analysis-preview-link-reasons');
            const summary = createElement('summary', 'small', t('reason.show'));
            summary.setAttribute('aria-label', t('reason.showFor', title));
            const body = createElement('div', 'small');
            const row = {item, status, details, summary, body, rendered:null};
            details.append(summary, body);
            details.addEventListener('toggle', () => fill(row));
            item.append(status, details);
            return row;
        }

        function update(row, edge) {
            row.edge = edge;
            const captions = new Set();
            for (const entry of edge.previewEvidence) {
                if (entry.kind === 'RECORDED') {
                    if (entry.provenance) captions.add(t('linkSource', entry.provenance));
                    if (entry.status) captions.add(t('linkStatus', evidence.statusLabel(entry.status)));
                }
                if (entry.kind === 'REVIEWED') captions.add(t(entry.provisional ? 'reviewingLink' : 'reviewedLink'));
            }
            row.status.textContent = [...captions].join(' · ');
            row.summary.title = evidence.summary(edge).text;
            fill(row);
        }

        function present(view) {
            if (!host || previous === view) return;
            if (previous && (previous.sourceKey !== view.sourceKey || previous.textVersion !== view.textVersion)) clear();
            previous = view;
            const edges = view.includedRelationships.filter(include);
            if (!edges.length) {
                rows.clear();
                list = null;
                host.textContent = t('noRecordedLinks');
                return;
            }
            if (!list) {
                list = createElement('ul', 'ps-3 mb-0');
                host.replaceChildren(list);
            }
            const byCode = new Map(view.nodes.map(node => [node.code, node]));
            const retained = new Set(edges.map(edge => edge.id));
            for (const [id, row] of rows) {
                if (retained.has(id)) continue;
                row.item.remove();
                rows.delete(id);
            }
            // Result order can vary between batches. Keep the reader's place and append new links.
            for (const edge of edges) {
                let row = rows.get(edge.id);
                if (!row) {
                    row = newRow(edge, byCode);
                    rows.set(edge.id, row);
                    list.append(row.item);
                }
                if (row.edge !== edge) update(row, edge);
            }
        }

        return Object.freeze({present, clear});
    }

    window.TaxonomyRelationshipEvidence = Object.freeze({create, disclosures, kinds:previewKinds, excerpt});
}());
