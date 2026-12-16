/* Project a stored architecture without reading UI state or mutating export evidence. */
(function () {
    'use strict';

    // The full sheet name and its abbreviated root share the same presentation.
    const architectureLayers = [
        ['CP', 'Capabilities', 1, 'layer-cap', '◆'],
        ['BP', 'Business Processes', 2, 'layer-proc', '▰'],
        ['BR', 'Business Roles', 2, 'layer-proc', '▰'],
        [null, 'Services', 3, 'layer-svc', '⬡'],
        ['CI', 'COI Services', 3, 'layer-svc', '⬡'],
        ['CR', 'Core Services', 3, 'layer-svc', '⬡'],
        [null, 'Applications', 4, 'layer-app', '▣'],
        ['UA', 'User Applications', 4, 'layer-app', '▣'],
        ['IP', 'Information Products', 5, 'layer-info', '◇'],
        ['CO', 'Communications Services', 6, 'layer-comm', '↔']
    ];

    function layerConfiguration(translate) {
        const config = Object.create(null);
        for (const [code, name, order, cls, icon] of architectureLayers) {
            const key = 'mermaid.layer.' + name.toLowerCase().replaceAll(' ', '.');
            const local = translate?.(key);
            config[name] = {order, cls, icon, label:local && local !== key ? local : name};
            if (code) config[code] = config[name];
        }
        return config;
    }

    function measurement(value, maximum) {
        return Number.isFinite(value) && value >= 0 && value <= maximum ? value : null;
    }

    // Mirror RequirementElementView.recordedRelevance(): an explicit value (including
    // zero) wins over the typed percentage. Candidate placeholders are not scores.
    function elementAssessment(element, candidate) {
        const {origin, scoreDetail} = element;
        const scoped = candidate || origin === 'RELATION_EVIDENCE' || origin === 'REQUIREMENT_EVIDENCE'
            || origin === 'CONDITIONAL_CONTRIBUTION';
        const proposal = origin === 'FRAGMENT_PROPOSAL';
        const effective = measurement(scoreDetail?.effectiveRelevance, 100);
        const relevance = proposal || (scoped && !scoreDetail) ? null
            : measurement(element.relevance, 1) ?? (effective !== null ? effective / 100 : null);
        const raw = scoped ? scoreDetail?.rawScore : element.directLlmScore ?? scoreDetail?.rawScore;
        // The scoped assessment table reports the typed score pair even when a
        // different relevance has been retained for the architecture diagram.
        const effectiveAssessment = scoped ? effective : relevance === null ? null : relevance * 100;
        return {relevance, relevanceUnrecorded:relevance === null,
            effectiveAssessment:proposal ? null : effectiveAssessment,
            rawAssessment:proposal ? null : measurement(raw, 100)};
    }

    function relationshipReason(relation) {
        if (relation.origin === 'FRAGMENT_PROPOSAL') {
            return [relation.presenceReason, relation.derivationReason].filter(Boolean).join(' · ') || relation.includedBecause || '';
        }
        return relation.derivationReason || relation.includedBecause || relation.presenceReason || '';
    }

    // Pure projection for the graph, layers, tables and filtered summary. The saved
    // architecture remains authoritative. Never sort or decorate its own collections.
    function projectArchitecture(view, {candidate = view?.candidateReview === true, german = false,
            visibleCodes = null, requireEndpoints = false, translate, layerConfig = layerConfiguration(translate)} = {}) {
        const byCode = new Map(), bySheet = new Map();
        const elements = [];
        const rows = value => Array.isArray(value) ? value : [];
        const hasCode = row => typeof row?.nodeCode === 'string' && row.nodeCode.trim();
        for (const original of rows(view?.includedElements)) {
            if (!hasCode(original) || (visibleCodes && !visibleCodes.has(original.nodeCode))) continue;
            const item = {...original, ...elementAssessment(original, candidate),
                includedBecause:original.includedBecause || original.presenceReason || ''};
            const names = original.catalogueTitles;
            if (german && names && typeof item.title === 'string' && item.title === names.en && typeof names.de === 'string' && names.de.trim()) {
                item.title = names.de;
                item.originalTitle = names.en !== names.de ? names.en : null;
            }
            elements.push(item);
            byCode.set(item.nodeCode, item);
            const sheet = item.taxonomySheet || 'Unknown';
            if (!bySheet.has(sheet)) {
                const config = Object.prototype.hasOwnProperty.call(layerConfig, sheet) ? layerConfig[sheet]
                    : {order:99, cls:'', icon:'⬜', label:sheet};
                bySheet.set(sheet, {sheet, config, elements:[]});
            }
            bySheet.get(sheet).elements.push(item);
        }
        const layers = [...bySheet.values()].sort((a,b) => a.config.order - b.config.order);
        const anchors = rows(view?.anchors).filter(a => hasCode(a) && (!visibleCodes || byCode.has(a.nodeCode)));
        const relationships = [];
        for (const relation of rows(view?.includedRelationships)) {
            if (!relation || typeof relation !== 'object') continue;
            if ((visibleCodes || requireEndpoints) && (!byCode.has(relation.sourceCode) || !byCode.has(relation.targetCode))) continue;
            const propagatedRelevance = measurement(relation.propagatedRelevance ?? relation.relevance, 1);
            relationships.push({...relation, includedBecause:relationshipReason(relation), propagatedRelevance,
                relevanceUnrecorded:candidate || relation.origin === 'FRAGMENT_PROPOSAL' || propagatedRelevance === null});
        }
        return {elements, relationships, anchors, byCode, layers, layerConfig, candidate};
    }

    // Fragment proposals remain visible but cannot establish a change risk.
    function changeHotspots({byCode, elements, relationships}) {
        const outgoing = new Map(), reaching = new Map(), risks = new Map();
        for (const {sourceCode, targetCode, origin} of relationships) {
            if (origin === 'FRAGMENT_PROPOSAL' || !byCode.get(sourceCode)?.anchor) continue;
            outgoing.set(sourceCode, (outgoing.get(sourceCode) || 0) + 1);
            if (!reaching.has(targetCode)) reaching.set(targetCode, new Set());
            reaching.get(targetCode).add(sourceCode);
        }
        for (const {nodeCode} of elements) {
            const out = outgoing.get(nodeCode) || 0, incoming = reaching.get(nodeCode)?.size || 0;
            if (out >= 2 || incoming >= 2) risks.set(nodeCode, {out, incoming});
        }
        return risks;
    }

    function hotspots(model, translate = key => key) {
        const hotspotReasons = Object.create(null);
        const risks = changeHotspots(model);
        for (const [code, {out, incoming}] of risks) {
            hotspotReasons[code] = [out >= 2 && translate('archview.hotspot.outgoing', out),
                incoming >= 2 && translate('archview.hotspot.incoming', incoming)].filter(Boolean).join(', ');
        }
        return {hotspotCodes:new Set(risks.keys()), hotspotReasons};
    }

    // Group links using sheet identities. A custom sheet name may contain an arrow.
    function layerLinks({relationships, byCode}, translate) {
        const links = new Map();
        for (const edge of relationships) {
            const from = byCode.get(edge.sourceCode)?.taxonomySheet;
            const to = byCode.get(edge.targetCode)?.taxonomySheet;
            if (!from || !to || from === to || !edge.relationType) continue;
            if (!links.has(from)) links.set(from, new Map());
            const targets = links.get(from);
            if (!targets.has(to)) targets.set(to, new Set());
            targets.get(to).add(edge.origin === 'FRAGMENT_PROPOSAL'
                ? edge.relationType + ' · ' + translate('relation.origin.fragment.proposal') : edge.relationType);
        }
        return (from, to) => Array.from(links.get(from)?.get(to) || []);
    }

    function compareNodes(a, b) {
        return Number(b.nodeCode.includes('-')) - Number(a.nodeCode.includes('-')) || b.relevance - a.relevance;
    }

    // Only fold siblings within their own layer. Keep intermediate parents visible
    // when they also have children, so that deep or cyclic source data loses no leaves.
    function groups(elements, byCode, containment) {
        const children = new Map(), containers = new Map(), hidden = new Set();
        if (containment) {
            for (const node of elements) {
                const parent = node.parentNodeCode && byCode.get(node.parentNodeCode);
                if (!parent || parent.taxonomySheet !== node.taxonomySheet || parent === node) continue;
                if (!children.has(parent)) children.set(parent, []);
                children.get(parent).push(node);
            }
            for (const [parent, items] of children) {
                if (items.some(item => children.has(item))) continue;
                if (items.length === 1) {
                    hidden.add(parent);
                } else {
                    containers.set(parent, items);
                    items.forEach(item => hidden.add(item));
                }
            }
        }
        return elements.filter(item => !hidden.has(item)).sort(compareNodes)
            .map(element => ({element, children:containers.get(element) || []}));
    }

    /** Derive only the extra data needed for the layer view. */
    function swimlanes(model, {containment = false, translate = key => key} = {}) {
        const links = layerLinks(model, translate);
        return model.layers.map(({sheet, config, elements}, i, layers) => {
            const previous = layers[i - 1]?.sheet;
            return {sheet, config, count:elements.length,
                incoming:links(previous, sheet), outgoing:links(sheet, previous),
                groups:groups(elements, model.byCode, containment)};
        });
    }

    window.TaxonomyArchitectureProjection = Object.freeze({projectArchitecture, layerConfiguration, hotspots, swimlanes});
})();
