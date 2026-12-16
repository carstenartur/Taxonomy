/* Impact-map and Explorer presentations. The shared architecture diagram owns SVG and interaction state. */
(function () {
    'use strict';

    var diagramApi = window.TaxonomyArchitectureDiagram;
    var MAX_VISIBLE_NODES = 80;
    var CARD_WIDTH = 230;
    var CARD_HEIGHT = 86;
    var DENSE_CARD_WIDTH = 206;
    var DENSE_CARD_HEIGHT = 72;
    var NODE_GAP = 18;
    var LAYER_GAP = 68;
    var OUTER_MARGIN = 38;
    var LAYER_HEADER_HEIGHT = 36;
    var CONTENT_TOP = 62;
    var instanceSequence = 0;

    function t(key) {
        var args = Array.prototype.slice.call(arguments, 1);
        if (window.TaxonomyI18n && window.TaxonomyI18n.t) {
            var translated = window.TaxonomyI18n.t.apply(null, [key].concat(args));
            if (translated !== key) return translated;
        }
        var fallbacks = {
            'impactmap.title': 'Requirement impact map',
            'impactmap.description': 'Stable layer layout. Select an element to inspect its evidence and relationships.',
            'impactmap.search.placeholder': 'Find code or title…',
            'impactmap.search.label': 'Search impact-map elements',
            'impactmap.inspect': 'Inspect an element',
            'impactmap.search.clear': 'Clear search',
            'impactmap.context': 'Context nodes',
            'impactmap.overview': 'Overview',
            'impactmap.focus': 'Focus',
            'impactmap.fit.whole': 'Fit whole scene',
            'impactmap.zoom.in': 'Zoom in',
            'impactmap.zoom.out': 'Zoom out',
            'impactmap.fullscreen': 'Fullscreen',
            'impactmap.exit.fullscreen': 'Exit fullscreen',
            'impactmap.kpi.direct': '{0} direct',
            'impactmap.kpi.elements': '{0} elements',
            'impactmap.kpi.relationships': '{0} relationships',
            'impactmap.kpi.layers': '{0} layers',
            'impactmap.kpi.hotspots': '{0} hotspots',
            'impactmap.status.visible': 'Showing {0} of {1} elements and {2} relationships.',
            'impactmap.status.search': '{0} matching elements; {1} currently visible.',
            'impactmap.status.omitted': '{0} lower-priority elements are omitted to keep the diagram readable.',
            'impactmap.status.limit': 'The diagram displays up to {0} elements.',
            'impactmap.empty': 'No architecture elements are available for this result.',
            'impactmap.unavailable': 'The impact map requires the D3 visualization library.',
            'impactmap.details.hint': 'Select an element or relationship to see the explanation, relevance and connected architecture elements.',
            'impactmap.details.selected': 'Selected element',
            'impactmap.details.relationship': 'Selected relationship',
            'impactmap.layer': 'Layer',
            'impactmap.layer.jump': 'Jump to layer',
            'impactmap.layer.unknown': 'Unknown layer',
            'impactmap.relevance': 'Relevance',
            'impactmap.distance': 'Distance',
            'impactmap.reason': 'Reason',
            'impactmap.type': 'Type',
            'impactmap.source': 'Source',
            'impactmap.target': 'Target',
            'impactmap.direct': 'Direct match',
            'impactmap.hop': 'Hop {0}',
            'impactmap.related': 'Connected relationships',
            'impactmap.open.graph': 'Open in Graph Explorer',
            'impactmap.focus.element': 'Focus this element',
            'impactmap.unfocus': 'Unfocus',
            'impactmap.select.source': 'Select source',
            'impactmap.select.target': 'Select target',
            'impactmap.no.relationships': 'No displayed relationships are connected to this element.',
            'impactmap.aria.diagram': 'Requirement impact map with {0} elements in {1} layers',
            'impactmap.aria.node': '{0}, {1}, relevance {2} percent, {3}',
            'impactmap.aria.relationship': '{0} from {1} to {2}',
            'impactmap.hotspot': 'Hotspot',
            'impactmap.search.hidden': 'The selected search result was hidden. Overview and context nodes were restored.',
            'impactmap.focus.empty': 'Select an element before switching to focus mode.',
            'impactmap.explorer.title': 'Query graph',
            'impactmap.explorer.description': 'Select an element or relationship to inspect the query evidence.',
            'impactmap.explorer.aria': 'Query graph with {0} elements in {1} layers',
            'impactmap.explorer.origin': 'Query origin',
            'impactmap.explorer.displayOrigin': 'Display-only query origin',
            'impactmap.explorer.origin.note': 'The diagram also shows the query origin.',
            'impactmap.explorer.useOrigin': 'Use as query origin',
            'impactmap.explorer.nodeSource': 'Element provenance',
            'impactmap.explorer.membership': 'Present in selected model',
            'impactmap.explorer.membership.yes': 'Yes',
            'impactmap.explorer.membership.no': 'No',
            'impactmap.explorer.propagatedRelevance': 'Propagated relevance',
            'impactmap.explorer.relationId': 'Relationship ID',
            'analysis.preview.graphTitle': 'Provisional architecture graph',
            'analysis.preview.graphDescription': 'Select an element or relationship to inspect its evidence.',
            'analysis.preview.graphLocalLegend': 'Card scores show local matches out of 100.',
            'analysis.preview.graphNoLocalScore': 'No local match score',
            'analysis.preview.graphLocalMatch': 'Local match',
            'analysis.preview.graphAssessment': 'Assessment',
            'analysis.preview.graphBidirectional': '{0} between {1} and {2}, both directions',
            'analysis.preview.graphAria': 'Provisional architecture graph with {0} elements in {1} layers',
            'analysis.preview.localScore': 'Local match {0}/100',
            'analysis.preview.assessed': 'Assessed relevance {0}/100',
            'analysis.preview.preparedOrigin': 'Found through a prepared relationship; no local match score',
            'analysis.preview.reviewUnassessed': 'Unreviewed',
            'analysis.preview.hit.direct': 'Direct',
            'analysis.preview.hit.indirect': 'Indirect',
            'analysis.preview.hit.filter': 'Show indirect hits',
            'analysis.preview.hit.rank': 'Search rank {0}',
            'analysis.preview.hit.relationship': 'From a recorded relationship',
            'analysis.preview.reason.showFor': 'Reason for {0}',
            'analysis.preview.reason.missingRelation': 'No rationale has been recorded for this relationship.',
            'analysis.preview.reviewProvisional': 'Provisional · {0}',
            'analysis.preview.reviewedLinks': 'Relationships checked for this requirement',
            'analysis.preview.reviewedLink': 'Verified by the analysis',
            'analysis.preview.reviewingLink': 'Preliminary analysis result',
            'analysis.preview.recordedLinks': 'Recorded relationships',
            'analysis.preview.preparedLinks': 'Prepared catalogue hypotheses',
            'analysis.preview.bundledSource': 'Shipped with the catalogue',
            'analysis.preview.localSource': 'Prepared on this installation',
            'analysis.preview.preparedConditions': 'Applicability conditions',
            'analysis.preview.linkAccepted': 'accepted',
            'analysis.preview.linkProposed': 'proposed',
            'analysis.preview.linkProvisional': 'provisional',
            'analysis.preview.evidenceField.nameEn': 'English name',
            'analysis.preview.evidenceField.nameDe': 'German name',
            'analysis.preview.evidenceField.descriptionEn': 'English description',
            'analysis.preview.evidenceField.descriptionDe': 'German description',
            'graph.evidence.edge': 'Recorded relationship evidence',
            'graph.evidence.provenance': 'Provenance',
            'graph.evidence.status': 'Recorded status',
            'graph.evidence.causation': 'Decision or rebuild reference',
            'graph.evidence.commit': 'Revision',
            'graph.evidence.confidence': 'Recorded confidence',
            'graph.evidence.notRecorded': 'Not recorded'
        };
        var template = fallbacks[key] || key;
        return template.replace(/\{(\d+)\}/g, function (match, index) {
            var valueIndex = parseInt(index, 10);
            return valueIndex < args.length ? String(args[valueIndex]) : match;
        });
    }

    function clamp(value, min, max) {
        return Math.max(min, Math.min(max, value));
    }

    function safeNumber(value, fallback) {
        var number = Number(value);
        return Number.isFinite(number) ? number : fallback;
    }

    function knownNumber(value) { return Number.isFinite(value) ? value : null; }
    function copyEvidence(value) { return value ? Object.freeze(Object.assign({}, value)) : null; }

    function createElement(tagName, className, text) {
        var element = document.createElement(tagName);
        if (className) element.className = className;
        if (text !== undefined && text !== null) element.textContent = text;
        return element;
    }

    function prefixForSheet(sheet) {
        if (!sheet) return '';
        if (/^[A-Z]{2}$/.test(sheet)) return sheet;
        var match = String(sheet).match(/^([A-Z]{2})(?:\b|[-_])/);
        return match ? match[1] : '';
    }

    // A caller can supply a candidate policy to render(..., {profile}) without branching in the
    // renderer. reasons(node) returns [label, text] pairs and assessment(node) an optional caption.
    // Both receive the normalized node with the original candidate in node.previewNode.
    const candidateProfiles = new WeakSet();
    function candidateProfile({reasons, assessment, actions, legend, title = 'analysis.preview.graphTitle'}) {
        if (typeof reasons !== 'function' || (assessment != null && typeof assessment !== 'function')
                || (actions != null && typeof actions !== 'function')) {
            throw new TypeError('Expected a candidate reasons function and optional assessment and actions functions');
        }
        const policy = {reasons, assessment};
        const profile = Object.freeze({
            title, description: 'analysis.preview.graphDescription', aria: 'analysis.preview.graphAria',
            candidate: true, className: ' is-preview', filter: 'analysis.preview.hit.filter', rank: rankPreviewNodes,
            adapt: adaptCandidate, edge: normalizeCandidateEdge, edgeType: previewType, evidence: renderPreviewEvidence,
            choice: node => candidateChoice(node, policy),
            card: (node, appearance, responsibility, model) => candidateCard(node, appearance, responsibility, model, policy),
            nodeDetails: (list, node) => candidateDetails(list, node, policy),
            actions, legend, relatedLimit: 12
        });
        candidateProfiles.add(profile);
        return profile;
    }

    const profiles = Object.freeze({
        live: candidateProfile({assessment: assessmentCaption, reasons: previewReasons,
            actions: explainAction, legend: 'analysis.preview.graphLocalLegend'}),
        hybrid: candidateProfile({reasons: searchReasons}),
        explorer: Object.freeze({
            title: 'impactmap.explorer.title', description: 'impactmap.explorer.description', aria: 'impactmap.explorer.aria',
            explorer: true, className: ' is-explorer', rank: rankExplorerNodes,
            adapt: adaptExplorer, edge: normalizeExplorerEdge, choice: explorerChoice, card: explorerCard,
            nodeDetails: renderExplorerNodeEvidence, actions: useOriginAction, edgeType: edge => edge.type,
            edgeDetails: explorerEdgeDetails, evidence: renderExplorerEdgeEvidence
        }),
        analysis: Object.freeze({
            title: 'impactmap.title', description: 'impactmap.description', aria: 'impactmap.aria.diagram',
            className: '', filter: 'impactmap.context', rank: rankNodes, refitOnResize: true,
            adapt: adaptAnalysis, edge: normalizeAnalysisEdge, choice: analysisChoice, card: analysisCard,
            nodeDetails: analysisDetails, actions: graphAction, edgeType: edge => edge.type,
            edgeDetails: analysisEdgeDetails, relatedLimit: 12, publish: publishAnalysisSelection
        })
    });

    function profileFor(options) {
        if (options?.profile != null) {
            if (candidateProfiles.has(options.profile)) return options.profile;
            if (!Object.hasOwn(profiles, options.profile)) throw new TypeError('Unknown impact-map profile ' + options.profile);
            return profiles[options.profile];
        }
        // Earlier callers supplied independent booleans, including normalizeEdges(..., true).
        if (options?.explorer) return profiles.explorer;
        if (options?.hybrid) return profiles.hybrid;
        return options === true || options?.preview ? profiles.live : profiles.analysis;
    }

    function adaptExplorer(normalized, node, originCode) {
        normalized.isOrigin = normalized.id === originCode;
        normalized.displayOnlyOrigin = normalized.isOrigin && node.displayOnlyOrigin === true;
        normalized.anchor = normalized.isOrigin;
        normalized.context = false;
        normalized.taxonomySheet = node.taxonomySheet ?? null;
        normalized.relevance = normalized.displayOnlyOrigin ? null : knownNumber(node.relevance);
        normalized.hop = normalized.hopDistance = normalized.displayOnlyOrigin ? 0 : knownNumber(node.hopDistance);
        normalized.includedBecause = node.includedBecause ?? null;
        normalized.nodeEvidence = normalized.displayOnlyOrigin ? null : copyEvidence(node.nodeEvidence);
    }

    function adaptCandidate(normalized, node) {
        normalized.localMatchScore = Number.isFinite(node.localMatchScore) ? clamp(node.localMatchScore, 0, 100) : null;
        normalized.assessedRelevance = Number.isFinite(node.assessedRelevance) ? clamp(node.assessedRelevance, 0, 1) : null;
        normalized.assessmentLabel = node.assessmentLabel || '';
        normalized.retrievalProvenance = node.retrievalProvenance || '';
        normalized.previewNode = node;
        normalized.sourceOrder = Number.isFinite(node.sourceOrder) ? node.sourceOrder : Infinity;
        var kind = window.TaxonomyPreviewModel.hitKind(node);
        normalized.matchLabel = kind ? t('analysis.preview.hit.' + kind) : '';
        normalized.context = kind === 'indirect';
        normalized.anchor = kind === 'direct';
    }

    function adaptAnalysis(normalized, node) {
        const proposed = node.origin === 'FRAGMENT_PROPOSAL';
        if (proposed) normalized.proposalLabel = t('node.origin.fragment.proposal');
        normalized.relevance = node.relevanceUnrecorded || proposed
            ? null : clamp(safeNumber(node.relevance, 0), 0, 1);
    }

    function normalizeNodes(nodes, options) {
        options = options || {};
        const profile = profileFor(options);
        var originCode = profile.explorer ? String(options.originCode || '').trim() : '';
        var anchors = options.anchorCodes instanceof Set ? options.anchorCodes : new Set(options.anchorCodes || []);
        var hotspots = options.hotspotCodes instanceof Set ? options.hotspotCodes : new Set(options.hotspotCodes || []);
        var reasons = options.hotspotReasons || {};
        var layerConfig = options.layerConfig || {};
        var byId = new Map();

        var rows = Array.isArray(nodes) ? nodes : [];
        if (originCode) rows = rows.concat({nodeCode: originCode, displayOnlyOrigin: true});
        rows.forEach(function (node) {
            var id = String(node.nodeCode || node.id || '').trim();
            if (!id || byId.has(id)) return;
            var sheet = node.taxonomySheet || node.taxonomyRoot;
            var config = layerConfig[sheet || 'Unknown'] || layerConfig[prefixForSheet(sheet)] || {};
            var hop = Math.max(0, Math.round(safeNumber(node.hopDistance, 0)));
            var anchor = anchors.has(id) || Boolean(node.anchor);
            var normalized = {
                id: id,
                title: String(node.title || node.name || id),
                sheet: String(sheet || 'Unknown'),
                sheetLabel: String(config.label || sheet || t('impactmap.layer.unknown')),
                layerOrder: safeNumber(config.order, 99),
                hop: hop,
                anchor: anchor,
                context: !anchor && hop > 0,
                hotspot: hotspots.has(id),
                hotspotReason: String(reasons[id] || ''),
                includedBecause: String(node.includedBecause || node.presenceReason || ''),
                catalogueOrigin: node.catalogueOrigin,
                catalogueTerm: node.catalogueTerm,
                responsibleUnit: node.responsibility && window.TaxonomyResponsibilityDisplay?.unit(node.responsibility)
            };
            profile.adapt(normalized, node, originCode);
            normalized.searchText = [normalized.id, normalized.title, normalized.sheetLabel].join(' ');
            if (normalized.responsibleUnit) normalized.searchText += ' ' + normalized.responsibleUnit.name;
            byId.set(id, normalized);
        });
        return Array.from(byId.values());
    }

    function normalizeExplorerEdge(edge, source, target, type) {
        var relationId = edge.relationId ?? null;
        var relevance = knownNumber(edge.propagatedRelevance), hop = knownNumber(edge.hopDistance);
        var evidence = copyEvidence(edge.evidence);
        var row = JSON.stringify([relationId, source, target, type, relevance, hop, evidence && [
            evidence.commitId, evidence.causationId, evidence.provenance, evidence.status, evidence.confidence
        ]]);
        return {id: relationId === null ? 'edge:' + row : 'relation:' + relationId,
            source: source, target: target, type: type, relevance: relevance, propagatedRelevance: relevance,
            hop: hop, hopDistance: hop, evidence: evidence, relationId: relationId, row: row};
    }

    function normalizeCandidateEdge(edge, source, target, type) {
        return {id: edge.id, row: edge.id, source, target, type, bidirectional: edge.bidirectional === true,
            previewEvidence: Array.isArray(edge.previewEvidence) ? edge.previewEvidence : []};
    }

    function normalizeAnalysisEdge(edge, source, target, type, index) {
        const proposed = edge.origin === 'FRAGMENT_PROPOSAL';
        const value = {id: 'edge-' + index + '-' + source + '-' + target, source, target, type,
            row: source + '\u0000' + target + '\u0000' + type,
            relevance: edge.relevanceUnrecorded || proposed ? null : clamp(safeNumber(edge.propagatedRelevance, edge.relevance || 0), 0, 1),
            includedBecause: String(edge.includedBecause || edge.presenceReason || edge.derivationReason || '')};
        if (proposed) value.proposalLabel = t('relation.origin.fragment.proposal');
        return value;
    }

    function normalizeEdges(edges, nodeById, options) {
        const profile = profileFor(options);
        const seen = new Set(), identities = new Map(), normalized = [];
        (Array.isArray(edges) ? edges : []).forEach(function (edge, index) {
            var source = String(edge.sourceCode || (edge.source && edge.source.id) || edge.source || '').trim();
            var target = String(edge.targetCode || (edge.target && edge.target.id) || edge.target || '').trim();
            var type = String(edge.relationType || edge.type || 'RELATED_TO');
            if (!source || !target || !nodeById.has(source) || !nodeById.has(target)) return;
            const candidate = profile.edge(edge, source, target, type, index);
            if (!candidate.row || seen.has(candidate.row)) return;
            seen.add(candidate.row);
            identities.set(candidate.id, (identities.get(candidate.id) || 0) + 1);
            normalized.push(candidate);
        });
        normalized.forEach(function (edge) {
            if (identities.get(edge.id) > 1) edge.id += ':' + edge.row;
            delete edge.row;
        });
        return normalized;
    }

    function rankNodes(left, right) {
        if (left.anchor !== right.anchor) return left.anchor ? -1 : 1;
        if (left.hotspot !== right.hotspot) return left.hotspot ? -1 : 1;
        if (right.relevance !== left.relevance) return right.relevance - left.relevance;
        return left.id.localeCompare(right.id);
    }

    function rankExplorerNodes(left, right) {
        if (left.isOrigin !== right.isOrigin) return left.isOrigin ? -1 : 1;
        if (left.hop !== right.hop) return (left.hop ?? Infinity) - (right.hop ?? Infinity);
        return (right.relevance ?? -1) - (left.relevance ?? -1) || left.id.localeCompare(right.id);
    }

    function orderPreviewNodes(left, right) {
        return left.sourceOrder - right.sourceOrder || left.id.localeCompare(right.id);
    }

    function rankPreviewNodes(left, right) {
        if (left.anchor !== right.anchor) return left.anchor ? -1 : 1;
        if (left.localMatchScore !== right.localMatchScore) {
            if (left.localMatchScore === null) return 1;
            if (right.localMatchScore === null) return -1;
            return right.localMatchScore - left.localMatchScore;
        }
        return orderPreviewNodes(left, right);
    }

    function visibleModel(state) {
        return diagramApi.visibleModel({ nodes: state.allNodes, edges: state.allEdges }, state,
            { modelNodes: MAX_VISIBLE_NODES, rankNodes: rankNodes });
    }

    function groupLayers(nodes) {
        var groups = new Map();
        nodes.forEach(function (node) {
            var key = node.sheet;
            if (!groups.has(key)) {
                groups.set(key, {
                    sheet: key,
                    label: node.sheetLabel,
                    order: node.layerOrder,
                    nodes: []
                });
            }
            groups.get(key).nodes.push(node);
        });

        return Array.from(groups.values()).sort(function (left, right) {
            if (left.order !== right.order) return left.order - right.order;
            return left.label.localeCompare(right.label);
        });
    }

    // Reuse vacant slots without moving any retained node or layer.
    function assignSlots(keys, slots) {
        var members = new Set(keys);
        for (var key of slots.keys()) if (!members.has(key)) slots.delete(key);
        var occupied = new Set(slots.values()), slot = 0;
        keys.forEach(function (key) {
            if (slots.has(key)) return;
            while (occupied.has(slot)) slot++;
            slots.set(key, slot);
            occupied.add(slot);
        });
    }

    function buildLayout(model, palette, slots, explorer) {
        palette = palette || diagramApi.taxonomyPalette();
        var dense = Boolean(slots) || explorer;
        var cardWidth = dense ? DENSE_CARD_WIDTH : CARD_WIDTH;
        var cardHeight = dense ? DENSE_CARD_HEIGHT : CARD_HEIGHT;
        var layers = groupLayers(model.nodes);
        if (slots) layers.sort(function (a, b) { return slots.columns.get(a.sheet) - slots.columns.get(b.sheet); });
        var columns = slots && layers.length ? slots.columns.get(layers[layers.length - 1].sheet) + 1 : layers.length;
        var maxRows = 1;
        layers.forEach(function (layer) {
            if (!slots) {
                layer.nodes.sort(explorer ? rankExplorerNodes : rankNodes);
                maxRows = Math.max(maxRows, layer.nodes.length);
                return;
            }
            var rows = slots.rows.get(layer.sheet);
            layer.nodes.forEach(function (node) { maxRows = Math.max(maxRows, rows.get(node.id) + 1); });
        });

        var width = OUTER_MARGIN * 2 + columns * cardWidth + Math.max(0, columns - 1) * LAYER_GAP;
        var height = CONTENT_TOP + maxRows * cardHeight + Math.max(0, maxRows - 1) * NODE_GAP + OUTER_MARGIN;
        var positions = new Map();

        layers.forEach(function (layer, layerIndex) {
            if (slots) layerIndex = slots.columns.get(layer.sheet);
            layer.color = palette.layer(layer.sheet);
            layer.x = OUTER_MARGIN + layerIndex * (cardWidth + LAYER_GAP);
            layer.y = 12;
            layer.width = cardWidth;
            layer.height = height - 24;
            layer.nodes.forEach(function (node, rowIndex) {
                if (slots) rowIndex = slots.rows.get(layer.sheet).get(node.id);
                positions.set(node.id, {
                    x: layer.x,
                    y: CONTENT_TOP + rowIndex * (cardHeight + NODE_GAP),
                    width: cardWidth,
                    height: cardHeight,
                    layerIndex: layerIndex,
                    rowIndex: rowIndex,
                    node: node
                });
            });
        });

        return {
            layers: layers,
            positions: positions,
            width: Math.max(width, 360),
            height: Math.max(height, 300)
        };
    }

    var previewNumberFormat = new Intl.NumberFormat(document.documentElement?.lang || undefined, { maximumFractionDigits: 1 });
    var explorerPercentFormat = new Intl.NumberFormat(document.documentElement?.lang || undefined,
        { style: 'percent', maximumSignificantDigits: 15 });
    var explorerScoreFormat = new Intl.NumberFormat(document.documentElement?.lang || undefined,
        { style: 'percent', maximumFractionDigits: 1 });

    function notRecorded(value) { return value === null || value === undefined || value === '' ? t('graph.evidence.notRecorded') : value; }
    function analysisPercent(value) {
        return value === null ? t('graph.evidence.notRecorded') : Math.round(value * 100) + '%';
    }

    function explorerPercent(value) { return Number.isFinite(value) ? explorerPercentFormat.format(value) : notRecorded(null); }
    function explorerScore(value) {
        if (value === null) return '—';
        if (value > 0 && value < 0.001) return '<' + explorerScoreFormat.format(0.001);
        return explorerScoreFormat.format(value);
    }
    function explorerDistance(value) { return value === null ? notRecorded(null) : t('impactmap.hop', value); }
    function explorerOrigin(node) {
        return node.isOrigin ? t(node.displayOnlyOrigin ? 'impactmap.explorer.displayOrigin' : 'impactmap.explorer.origin') : '';
    }

    function localScore(node) {
        return window.TaxonomyPreviewModel.formatLocalScore(node.localMatchScore, previewNumberFormat);
    }

    function localCaption(node) {
        if (node.localMatchScore !== null) return t('analysis.preview.localScore', localScore(node));
        if (node.previewNode.searchRank) return t('analysis.preview.hit.rank', node.previewNode.searchRank);
        if (node.retrievalProvenance === 'RECORDED_RELATION') return t('analysis.preview.hit.relationship');
        if (node.retrievalProvenance === 'ARCHITECTURE_FRAGMENT') return t('analysis.preview.fragments.origin');
        return t(node.retrievalProvenance === 'PREPARED_RELATION' ? 'analysis.preview.preparedOrigin' : 'analysis.preview.graphNoLocalScore');
    }

    function assessmentCaption(node) {
        var score = node.assessedRelevance === null ? '' : t('analysis.preview.assessed', previewNumberFormat.format(node.assessedRelevance * 100));
        var label = [score, node.assessmentLabel].filter(Boolean).join(' · ') || t('analysis.preview.reviewUnassessed');
        return node.previewNode.reviewProvisional ? t('analysis.preview.reviewProvisional', label) : label;
    }

    var previewKinds = { RECORDED: 'analysis.preview.recordedLinks', PREPARED: 'analysis.preview.preparedLinks',
        REVIEWED: 'analysis.preview.reviewedLinks' };

    function searchReasons(node) {
        return [[t('analysis.preview.reason.origin'),
            t(node.context ? 'analysis.preview.reason.recorded' : 'analysis.preview.reason.search')]];
    }

    function previewReasons(node) {
        return window.TaxonomyPreviewModel.reasonRows(node.previewNode, key => t('analysis.preview.' + key));
    }

    // The title gives a short, literal excerpt. Selection opens all evidence, including conditions.
    function excerpt(value) {
        const text = String(value || '').trim().replace(/\s+/g, ' ');
        return text.length > 240 ? text.slice(0, 239) + '…' : text;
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
        var key = 'mermaid.relation.' + edge.type.toLowerCase().replaceAll('_', '.');
        var translated = t(key);
        return translated === key ? edge.type : translated;
    }

    function edgeKinds(edge) {
        return Object.keys(previewKinds).filter(function (kind) {
            return edge.previewEvidence.some(function (entry) { return entry.kind === kind; });
        });
    }

    function directionArrow(edge) { return edge.bidirectional ? ' ↔ ' : ' → '; }

    var captionContext;
    function captionWidth(label) {
        if (captionContext === undefined) {
            captionContext = document.createElement?.('canvas')?.getContext?.('2d') || null;
            if (captionContext) captionContext.font = '650 9px system-ui';
        }
        return (captionContext ? captionContext.measureText(label).width : label.length * 5.5) + 6;
    }

    function analysisCard(node, appearance, responsibility) {
        var score = analysisPercent(node.relevance);
        var distance = node.proposalLabel || (node.anchor ? t('impactmap.direct') : t('impactmap.hop', node.hop));
        appearance.ariaLabel = (node.relevance === null ? [node.id, node.title, score, distance].join(', ')
            : t('impactmap.aria.node', node.id, node.title, Math.round(node.relevance * 100), distance)) + responsibility;
        appearance.score = (node.anchor ? '★ ' : '') + score;
        if (node.relevance === null) appearance.scoreWidth = appearance.width / 2;
        appearance.meta = node.proposalLabel || distance + ' · ' + node.sheetLabel;
        appearance.tooltip = node.id + ' — ' + node.title + responsibility + '\n' + node.sheetLabel + '\n' + score + '\n'
            + (node.proposalLabel ? node.proposalLabel + '\n' : '')
            + (node.includedBecause || '') + (node.hotspotReason ? '\n' + t('impactmap.hotspot') + ': ' + node.hotspotReason : '');
    }

    function explorerCard(node, appearance) {
        var nodeDistance = explorerDistance(node.hop);
        var values = [node.id, node.title, node.sheetLabel, explorerPercent(node.relevance), nodeDistance, explorerOrigin(node)].filter(Boolean);
        appearance.score = explorerScore(node.relevance);
        appearance.meta = explorerOrigin(node) || nodeDistance;
        appearance.ariaLabel = [node.id, node.title, node.sheetLabel, t('impactmap.relevance') + ' ' + explorerPercent(node.relevance),
            t('impactmap.distance') + ' ' + nodeDistance, explorerOrigin(node)].filter(Boolean).join(', ');
        appearance.tooltip = values.concat(node.includedBecause || []).join('\n');
    }

    function candidateCard(node, appearance, responsibility, model, profile) {
        var local = localCaption(node), assessment = profile.assessment?.(node) || '';
        if (node.context) appearance.className += ' is-indirect';
        var item = node.previewNode;
        var reason = item.reviewReason || item.reviewContributions?.[0]?.text || item.reviewQuestion;
        var explanation = reason || (item.llmExplanation && t('analysis.preview.reason.generated') + ' · ' + item.llmExplanation);
        var hint = excerpt(explanation || profile.reasons(node)[0]?.[1]);
        if (!explanation && node.context) {
            const link = model.edges.find(edge => edge.source === node.id || edge.target === node.id);
            if (link) hint += '\n' + link.source + directionArrow(link) + link.target + ' · ' + previewType(link);
        }
        var caption = [node.matchLabel, local, assessment].filter(Boolean).join(', ');
        appearance.score = item.searchRank ? '#' + item.searchRank : node.localMatchScore === null ? '—' : localScore(node) + '/100';
        const cardState = item.reviewProvisional && item.assessmentLabel ? item.assessmentLabel + ' …' : assessment;
        appearance.meta = [node.matchLabel, cardState].filter(Boolean).join(' · ') + (explanation ? ' ⓘ' : '');
        appearance.ariaLabel = [node.id, node.title, node.sheetLabel, caption,
            explanation && t('analysis.preview.reason.available')].filter(Boolean).join(', ') + responsibility;
        appearance.tooltip = [node.id + ' — ' + node.title + responsibility, caption, hint].join('\n');
    }

    function layoutScene(model, slots, explorer, profile = explorer ? profiles.explorer : slots ? profiles.live : profiles.analysis) {
        var dense = Boolean(slots) || explorer;
        var palette = diagramApi.taxonomyPalette(), layout = buildLayout(model, palette, slots, explorer);
        var lanes = diagramApi.relationshipLanes(model.edges, dense);
        var positions = dense ? Array.from(layout.positions.values()) : [], occupiedCaptions = [];
        var bounds = {x: 0, y: 0, width: layout.width, height: layout.height};
        return {
            bounds: bounds,
            layers: layout.layers.map(function (layer) {
                return Object.assign({}, layer, {
                    backgroundFill: diagramApi.rgba(layer.color, 0.075),
                    headerHeight: LAYER_HEADER_HEIGHT,
                    headerStroke: diagramApi.rgba(layer.color, 0.72),
                    textColor: diagramApi.readableTextColor(layer.color),
                    count: layer.nodes.length,
                    labelOffsetY: 30
                });
            }),
            nodes: model.nodes.map(function (node) {
                var position = layout.positions.get(node.id);
                var color = palette.layer(node.sheet), textColor = diagramApi.readableTextColor(color);
                var responsibility = node.responsibleUnit ? ' · ' + t('views.diagram.responsibleUnit', node.responsibleUnit.name) : '';
                var appearance = {
                    x: position.x, y: position.y, width: position.width, height: position.height, prefix: 'impact-map',
                    className: 'impact-map-node' + (dense ? ' is-dense' : '') + (node.anchor ? ' is-anchor' : '') + (node.hotspot ? ' is-hotspot' : ''),
                    color: color, textColor: textColor, scoreWidth: 56, metaY: dense ? 64 : 77,
                    dense: dense, titleFontSize: dense ? 14 : 12,
                    scoreFill: diagramApi.rgba(textColor, textColor === '#ffffff' ? 0.18 : 0.12),
                    titleLines: diagramApi.wrapLabel(node.title, 32, node.responsibleUnit ? 1 : 2)
                };
                profile.card(node, appearance, responsibility, model);
                return Object.assign({}, node, appearance);
            }),
            edges: model.edges.map(function (edge) {
                var source = layout.positions.get(edge.source), target = layout.positions.get(edge.target);
                var type = profile.edgeType(edge);
                var kinds = slots ? edgeKinds(edge) : [];
                var origin = edge.proposalLabel || kinds.map(function (kind) { return t(previewKinds[kind]); }).join(' · ');
                var direction = t(edge.bidirectional ? 'analysis.preview.graphBidirectional' : 'impactmap.aria.relationship', type, edge.source, edge.target);
                var lane = lanes.get(edge.id) || 0;
                var summary = slots && previewEdgeSummary(edge);
                var label = type;
                if (edge.proposalLabel) label += ' ?';
                if (summary?.reviewed) label += summary.reviewed.provisional ? ' …' : ' ✓';
                if (summary?.reason) label += ' ⓘ';
                var route = diagramApi.edgeLayout(source, target, lane, captionWidth(label));
                var caption = dense && diagramApi.placeEdgeCaption(route, positions, occupiedCaptions);
                // Keep the relationship name readable in narrow lanes, even if its indicators do not fit.
                if (slots && !caption && label !== type) {
                    label = type;
                    route = diagramApi.edgeLayout(source, target, lane, captionWidth(label));
                    caption = diagramApi.placeEdgeCaption(route, positions, occupiedCaptions);
                }
                var left = Math.min(bounds.x, route.bounds.left - 4), top = Math.min(bounds.y, route.bounds.top - 4);
                bounds.width = Math.max(bounds.x + bounds.width, route.bounds.right + 4) - left;
                bounds.height = Math.max(bounds.y + bounds.height, route.bounds.bottom + 4) - top;
                bounds.x = left;
                bounds.y = top;
                return Object.assign({}, edge, {
                    sourceId: edge.source, targetId: edge.target, prefix: 'impact-map',
                    className: ['impact-map-edge-group'].concat(kinds.map(function (kind) { return 'is-preview-' + kind.toLowerCase(); })).join(' '),
                    pathClass: 'impact-map-edge',
                    path: route.path, color: palette.relation(edge.type),
                    // Keep the command name stable as new evidence arrives.
                    ariaLabel: [direction, origin].filter(Boolean).join(', '),
                    ariaDescription: summary?.text,
                    tooltip: edge.source + directionArrow(edge) + edge.target + '\n' + [type, origin, edge.includedBecause, summary?.text].filter(Boolean).join('\n'),
                    label: label,
                    labelX: dense ? route.labelX : (source.x + source.width / 2 + target.x + target.width / 2) / 2,
                    labelY: dense ? (caption ? caption.y : route.labelY) : (source.y + source.height / 2 + target.y + target.height / 2) / 2 - 5,
                    showLabel: !dense || Boolean(caption)
                });
            })
        };
    }

    function createButton(icon, label, title) {
        var button = createElement('button', 'impact-map-button');
        button.type = 'button';
        button.title = title || label;
        button.setAttribute('aria-label', title || label);
        var iconSpan = createElement('span', 'impact-map-button-icon', icon);
        iconSpan.setAttribute('aria-hidden', 'true');
        button.appendChild(iconSpan);
        if (label) {
            button.appendChild(createElement('span', 'impact-map-button-label', label));
        }
        return button;
    }

    function createKpi(icon, text) {
        var element = createElement('span', 'impact-map-kpi');
        var iconElement = createElement('span', '', icon);
        iconElement.setAttribute('aria-hidden', 'true');
        element.appendChild(iconElement);
        var value = createElement('span', '', text);
        element.appendChild(value);
        element._value = value;
        return element;
    }

    function publishAnalysisSelection(id) {
        if (id) window.TaxonomyGraph?.selectNode?.(id);
        document.dispatchEvent(new CustomEvent('taxonomy:architecture-selection', {
            detail: { kind: 'analysis', elementId: id }
        }));
    }

    function candidateChoice(node, profile) {
        return [node.id, node.title, node.matchLabel, localCaption(node), profile.assessment?.(node)].filter(Boolean).join(' · ');
    }

    function analysisChoice(node) {
        return (node.proposalLabel || analysisPercent(node.relevance)) + ' · ' + node.id + ' · ' + node.title;
    }

    function explorerChoice(node) {
        return [node.id, node.title, explorerOrigin(node), explorerDistance(node.hop), explorerPercent(node.relevance)]
            .filter(Boolean).join(' · ');
    }

    function candidateDetails(list, node, profile) {
        if (node.matchLabel) appendDetailPair(list, t('analysis.preview.hit.type'), node.matchLabel);
        appendDetailPair(list, t('analysis.preview.graphLocalMatch'), node.localMatchScore === null ? localCaption(node) : localScore(node) + '/100');
        if (profile.assessment) appendDetailPair(list, t('analysis.preview.graphAssessment'), profile.assessment(node));
        for (const [label, text] of profile.reasons(node)) {
            appendDetailPair(list, label, text);
        }
    }

    function analysisDetails(list, node) {
        appendDetailPair(list, t('impactmap.relevance'), analysisPercent(node.relevance));
        if (node.proposalLabel) appendDetailPair(list, t('archview.col.origin'), node.proposalLabel);
        else appendDetailPair(list, t('impactmap.distance'), node.anchor ? t('impactmap.direct') : t('impactmap.hop', node.hop));
        appendDetailPair(list, t('impactmap.reason'), node.includedBecause || node.hotspotReason || '—');
    }

    function analysisEdgeDetails(list, edge) {
        if (edge.proposalLabel) appendDetailPair(list, t('archview.col.origin'), edge.proposalLabel);
        appendDetailPair(list, t('impactmap.relevance'), analysisPercent(edge.relevance));
        appendDetailPair(list, t('impactmap.reason'), edge.includedBecause || '—');
    }

    function explorerEdgeDetails(list, edge) {
        appendDetailPair(list, t('impactmap.explorer.relationId'), notRecorded(edge.relationId));
        appendDetailPair(list, t('impactmap.explorer.propagatedRelevance'), explorerPercent(edge.propagatedRelevance));
        appendDetailPair(list, t('impactmap.distance'), explorerDistance(edge.hop));
    }

    function explainAction(actions, node, options) {
        if (typeof options.onExplain !== 'function') return;
        const progress = createElement('p', 'small mb-1');
        progress.setAttribute('role','status');
        const explanation = detailsButton('analysis.preview.reason.generate', function () {
            options.onExplain(node.id,explanation,progress);
        });
        actions.appendChild(explanation);
        actions.appendChild(progress);
    }

    function useOriginAction(actions, node, options) {
        if (node.isOrigin || typeof options.onUseAsOrigin !== 'function') return;
        actions.appendChild(detailsButton('impactmap.explorer.useOrigin', function () { options.onUseAsOrigin(node.id); }));
    }

    function graphAction(actions, node) {
        actions.appendChild(detailsButton('impactmap.open.graph', function () {
            if (window.TaxonomyGraph && window.TaxonomyGraph.openGraphExplorer) {
                window.TaxonomyGraph.openGraphExplorer(node.id);
            }
        }));
    }

    function appendDetailPair(list, label, value) {
        list.appendChild(createElement('dt', '', label));
        list.appendChild(createElement('dd', '', value === null || value === undefined || value === '' ? '—' : value));
    }

    function detailsButton(labelKey, handler, action) {
        var button = createElement('button', 'btn btn-sm btn-outline-primary', t(labelKey));
        button.type = 'button';
        button.dataset.impactMapAction = action || labelKey;
        button.addEventListener('click', handler);
        return button;
    }

    function renderExplorerNodeEvidence(list, node) {
        var evidence = node.nodeEvidence;
        var source = evidence?.source;
        var sourceKey = 'graph.node.source.' + source;
        var sourceLabel = source && t(sourceKey);
        var membership = evidence?.presentInSelectedModel;
        appendDetailPair(list, t('impactmap.relevance'), explorerPercent(node.relevance));
        appendDetailPair(list, t('impactmap.distance'), explorerDistance(node.hop));
        appendDetailPair(list, t('impactmap.reason'), notRecorded(node.includedBecause || explorerOrigin(node)));
        appendDetailPair(list, t('impactmap.explorer.nodeSource'), notRecorded(sourceLabel === sourceKey ? source : sourceLabel));
        appendDetailPair(list, t('graph.evidence.commit'), notRecorded(evidence?.commitId));
        appendDetailPair(list, t('impactmap.explorer.membership'), typeof membership === 'boolean'
            ? t(membership ? 'impactmap.explorer.membership.yes' : 'impactmap.explorer.membership.no') : notRecorded(null));
    }

    function renderPreviewEvidence(parent, edge) {
        var statuses = { ACCEPTED: 'linkAccepted', PROPOSED: 'linkProposed', PROVISIONAL: 'linkProvisional' };
        // Show the requirement evidence first, keeping catalogue evidence separate and intact.
        const entries = edge.previewEvidence.slice().sort((a, b) => Number(b.kind === 'REVIEWED') - Number(a.kind === 'REVIEWED'));
        entries.forEach(function (entry) {
            if (!Object.hasOwn(previewKinds, entry.kind)) return;
            var section = createElement('section', 'impact-map-preview-evidence');
            section.appendChild(createElement('h6', 'impact-map-related-title', t(previewKinds[entry.kind])));
            var list = createElement('dl', 'impact-map-detail-grid');
            if (entry.kind === 'PREPARED' && window.TaxonomyPreviewModel)
                appendDetailPair(list, t('graph.evidence.provenance'), t(window.TaxonomyPreviewModel.preparedSourceKey(entry)));
            if (entry.provenance) appendDetailPair(list, t('graph.evidence.provenance'), entry.provenance);
            if (entry.causationId) appendDetailPair(list, t('graph.evidence.causation'), entry.causationId);
            var content = previewContent(entry);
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
                var statusKey = statuses[String(entry.status).toUpperCase()];
                appendDetailPair(list, t('graph.evidence.status'), statusKey ? t('analysis.preview.' + statusKey) : entry.status);
            }
            if (entry.kind !== 'REVIEWED' || !content.rationale)
                appendDetailPair(list, t('impactmap.reason'), content.rationale || t('analysis.preview.reason.missingRelation'));
            if (entry.kind !== 'REVIEWED' && content.condition && !content.conditions?.includes(content.condition))
                appendDetailPair(list, t('analysis.preview.reason.condition'), content.condition);
            if (list.children.length) section.appendChild(list);
            if (entry.kind !== 'REVIEWED' && content.conditions?.length) {
                section.appendChild(createElement('strong', 'small', t('analysis.preview.preparedConditions')));
                var conditions = createElement('ul', 'small');
                content.conditions.forEach(function (condition) { conditions.appendChild(createElement('li', '', condition)); });
                section.appendChild(conditions);
            }
            (entry.evidence || []).forEach(function (evidence) {
                var key = 'analysis.preview.evidenceField.' + evidence.field;
                var field = t(key);
                section.appendChild(createElement('small', 'text-body-secondary', evidence.code + ' · ' + (field === key ? evidence.field : field)));
                section.appendChild(createElement('blockquote', 'small border-start ps-2 text-break', evidence.quote));
            });
            const publications = window.TaxonomyCataloguePublications?.list(entry);
            if (publications) section.appendChild(publications);
            parent.appendChild(section);
        });
    }

    function renderExplorerEdgeEvidence(parent, edge) {
        var evidence = edge.evidence;
        parent.appendChild(createElement('h6', 'impact-map-related-title mt-2', t('graph.evidence.edge')));
        var list = createElement('dl', 'impact-map-detail-grid');
        appendDetailPair(list, t('graph.evidence.commit'), notRecorded(evidence?.commitId));
        appendDetailPair(list, t('graph.evidence.causation'), notRecorded(evidence?.causationId));
        appendDetailPair(list, t('graph.evidence.provenance'), notRecorded(evidence?.provenance));
        appendDetailPair(list, t('graph.evidence.status'), notRecorded(evidence?.status));
        appendDetailPair(list, t('graph.evidence.confidence'), explorerPercent(evidence?.confidence));
        parent.appendChild(list);
    }

    function renderNodeDetails(context, node) {
        const {profile, details, options, diagram, selectRelatedNode, nodeById, currentView} = context;
        details.classList.remove('is-empty');
        details.replaceChildren();
        var primary = createElement('div', 'impact-map-detail-primary');
        var detailHeading = createElement('div', 'impact-map-detail-heading');
        detailHeading.appendChild(createElement('span', 'impact-map-detail-title', node.title));
        detailHeading.appendChild(createElement('span', 'impact-map-detail-code', node.id));
        primary.appendChild(detailHeading);

        var list = createElement('dl', 'impact-map-detail-grid');
        appendDetailPair(list, t('impactmap.layer'), node.sheetLabel);
        profile.nodeDetails(list, node);
        if (node.catalogueOrigin) {
            for (const field of ['source', 'reference', 'edition']) {
                const value = node.catalogueOrigin[field];
                if (value) appendDetailPair(list, t('catalogue.origin.' + field), value);
            }
        }
        if (node.responsibleUnit) {
            appendDetailPair(list, t('responsibility.unit'), node.responsibleUnit.name);
            appendDetailPair(list, t('responsibility.assignmentSource'), node.responsibleUnit.sourceId);
        }
        primary.appendChild(list);

        var actions = createElement('div', 'impact-map-detail-actions');
        profile.actions?.(actions, node, options);
        actions.appendChild(detailsButton(currentView.state.mode === 'focus' ? 'impactmap.unfocus' : 'impactmap.focus.element', function () {
            if (diagram.getState().mode === 'focus') diagram.unfocus();
            else diagram.focus(node.id);
        }, 'focus-toggle'));
        primary.appendChild(actions);
        details.appendChild(primary);

        var related = createElement('div', 'impact-map-related');
        related.appendChild(createElement('div', 'impact-map-related-title', t('impactmap.related')));
        var relatedList = createElement('div', 'impact-map-related-list');
        var relationships = currentView.model.edges.filter(function (edge) {
            return edge.source === node.id || edge.target === node.id;
        });
        if (profile.relatedLimit) relationships = relationships.slice(0, profile.relatedLimit);
        if (relationships.length === 0) {
            relatedList.appendChild(createElement('div', 'text-muted small', t('impactmap.no.relationships')));
        } else {
            relationships.forEach(function (edge) {
                var outgoing = edge.source === node.id;
                var otherId = outgoing ? edge.target : edge.source;
                var other = nodeById.get(otherId);
                var button = createElement('button', 'impact-map-related-item');
                button.type = 'button';
                button.dataset.impactMapAction = 'relation:' + edge.id;
                var direction = edge.bidirectional ? '↔ ' : outgoing ? '→ ' : '← ';
                button.appendChild(createElement(
                    'span',
                    'impact-map-related-code',
                    direction + otherId + (other && other.title !== otherId ? ' — ' + other.title : '')
                ));
                var caption = edge.label || edge.type;
                var label = edge.ariaLabel;
                if (edge.relationId != null) {
                    caption += ' · ' + edge.relationId;
                    label += ', ' + t('impactmap.explorer.relationId') + ' ' + edge.relationId;
                }
                button.appendChild(createElement('span', 'impact-map-related-type', caption));
                if (profile.evidence) button.setAttribute('aria-label', label);
                if (edge.ariaDescription) button.setAttribute('aria-description', edge.ariaDescription);
                button.addEventListener('click', function () {
                    if (profile.evidence) {
                        diagram.select(null, edge.id);
                        details.focus({preventScroll: true});
                    } else selectRelatedNode(otherId);
                });
                relatedList.appendChild(button);
            });
        }
        related.appendChild(relatedList);
        details.appendChild(related);
    }

    function renderEdgeDetails(context, edge) {
        const {profile, details, selectRelatedNode, nodeById} = context;
        details.classList.remove('is-empty');
        details.replaceChildren();
        var primary = createElement('div', 'impact-map-detail-primary');
        var detailHeading = createElement('div', 'impact-map-detail-heading');
        var type = profile.edgeType(edge);
        var arrow = directionArrow(edge);
        detailHeading.appendChild(createElement('span', 'impact-map-detail-title', type));
        detailHeading.appendChild(createElement('span', 'impact-map-detail-code', edge.source + arrow + edge.target));
        primary.appendChild(detailHeading);

        var list = createElement('dl', 'impact-map-detail-grid');
        appendDetailPair(list, t('impactmap.source'), edge.source);
        appendDetailPair(list, t('impactmap.target'), edge.target);
        appendDetailPair(list, t('impactmap.type'), type);
        profile.edgeDetails?.(list, edge);
        primary.appendChild(list);

        var actions = createElement('div', 'impact-map-detail-actions');
        actions.appendChild(detailsButton('impactmap.select.source', function () {
            selectRelatedNode(edge.source);
        }));
        actions.appendChild(detailsButton('impactmap.select.target', function () {
            selectRelatedNode(edge.target);
        }));
        primary.appendChild(actions);
        details.appendChild(primary);

        var related = createElement('div', 'impact-map-related');
        related.appendChild(createElement('div', 'impact-map-related-title', t('impactmap.details.relationship')));
        var sourceNode = nodeById.get(edge.source);
        var targetNode = nodeById.get(edge.target);
        related.appendChild(createElement(
            'div',
            'small',
            (sourceNode ? sourceNode.title : edge.source) + arrow + (targetNode ? targetNode.title : edge.target)
        ));
        profile.evidence?.(related, edge);
        details.appendChild(related);
    }

    function renderDetails(context) {
        const {currentView, nodeById, details, profile} = context;
        const {selectedNodeId, selectedEdgeId} = currentView.state;
        const node = selectedNodeId && nodeById.get(selectedNodeId);
        if (node) return renderNodeDetails(context, node);
        const edge = selectedEdgeId && currentView.model.edges.find(candidate => candidate.id === selectedEdgeId);
        if (edge) return renderEdgeDetails(context, edge);
        details.className = 'impact-map-details is-empty';
        details.textContent = t(profile.evidence ? profile.description : 'impactmap.details.hint');
    }

    function resultNodeCount(nodes) {
        return nodes.filter(node => !node.displayOnlyOrigin).length;
    }

    function createSummary(root, profile, options, instanceId) {
        var header = createElement('div', 'impact-map-workbench-header');
        var heading = createElement('div', 'impact-map-heading');
        var title = createElement('h6', 'impact-map-title', options.policyTitle || t(profile.title));
        title.id = instanceId + '-title';
        heading.appendChild(title);
        if (!profile.candidate) heading.appendChild(createElement('p', 'impact-map-subtitle', t(profile.description)));
        header.appendChild(heading);

        var kpis = createElement('div', 'impact-map-kpis');
        var directKpi = createKpi('🎯', '');
        var elementKpi = createKpi('▦', '');
        var relationKpi = createKpi('↗', '');
        var layerKpi = createKpi('▤', '');
        var hotspotKpi = createKpi('⚠', '');
        (profile.explorer ? [elementKpi, relationKpi, layerKpi] : [directKpi, elementKpi, relationKpi, layerKpi, hotspotKpi]).forEach(function (kpi) {
            kpis.appendChild(kpi);
        });
        header.appendChild(kpis);
        root.appendChild(header);
        if (profile.candidate) {
            var legend = createElement('div', 'impact-map-preview-legend');
            var legendKeys = new Map();
            if (profile.legend) legend.appendChild(createElement('span', '', t(profile.legend)));
            Object.keys(previewKinds).forEach(function (kind) {
                const key = createElement('span', 'impact-map-preview-legend-key is-preview-' + kind.toLowerCase(), t(previewKinds[kind]));
                legendKeys.set(kind, key);
                legend.appendChild(key);
            });
            root.appendChild(legend);
        }

        return function updateSummary(model) {
            var visibleNodes = model.nodes;
            if (profile.candidate) {
                const shown = new Set(model.edges.flatMap(edgeKinds));
                legend.hidden = !profile.legend && !shown.size;
                legendKeys.forEach((key, kind) => { key.hidden = !shown.has(kind); });
            }
            var direct = visibleNodes.filter(function (node) { return node.anchor; }).length;
            var hotspots = visibleNodes.filter(function (node) { return node.hotspot; }).length;
            directKpi._value.textContent = t('impactmap.kpi.direct', direct);
            elementKpi._value.textContent = t('impactmap.kpi.elements', resultNodeCount(visibleNodes));
            relationKpi._value.textContent = t('impactmap.kpi.relationships', model.edges.length);
            layerKpi._value.textContent = t('impactmap.kpi.layers', model.layers.length);
            hotspotKpi._value.textContent = t('impactmap.kpi.hotspots', hotspots);
            hotspotKpi.hidden = hotspots === 0;
        };
    }

    function createToolbar(profile, diagram, fullscreenSurface, isActive) {
        let listedLayers = null;
        var toolbar = createElement('div', 'impact-map-toolbar');
        toolbar.setAttribute('role', 'toolbar');
        toolbar.setAttribute('aria-label', t(profile.title));

        var searchWrap = createElement('div', 'impact-map-search-wrap');
        var searchInput = createElement('input', 'impact-map-search');
        searchInput.type = 'search';
        searchInput.placeholder = t('impactmap.search.placeholder');
        searchInput.setAttribute('aria-label', t('impactmap.search.label'));
        var clearSearch = createElement('button', 'impact-map-search-clear', '×');
        clearSearch.type = 'button';
        clearSearch.title = t('impactmap.search.clear');
        clearSearch.setAttribute('aria-label', t('impactmap.search.clear'));
        clearSearch.hidden = true;
        searchWrap.appendChild(searchInput);
        searchWrap.appendChild(clearSearch);
        toolbar.appendChild(searchWrap);

        var contextLabel = createElement('label', 'impact-map-toggle');
        var contextCheckbox = createElement('input');
        contextCheckbox.type = 'checkbox';
        contextCheckbox.checked = true;
        contextLabel.appendChild(contextCheckbox);
        if (profile.filter) {
            contextLabel.appendChild(createElement('span', '', t(profile.filter)));
            toolbar.appendChild(contextLabel);
        }

        var modeGroup = createElement('div', 'impact-map-button-group');
        var overviewButton = createButton('▦', t('impactmap.overview'), t('impactmap.overview'));
        overviewButton.setAttribute('aria-pressed', 'true');
        var focusButton = createButton('◎', t('impactmap.focus'), t('impactmap.focus'));
        focusButton.setAttribute('aria-pressed', 'false');
        modeGroup.appendChild(overviewButton);
        modeGroup.appendChild(focusButton);
        toolbar.appendChild(modeGroup);

        var zoomGroup = createElement('div', 'impact-map-button-group');
        var zoomOutButton = createButton('−', '', t('impactmap.zoom.out'));
        var fitButton = createButton('⊙', t('impactmap.fit.whole'), t('impactmap.fit.whole'));
        var zoomInButton = createButton('+', '', t('impactmap.zoom.in'));
        var fullscreenButton = createButton('⛶', '', t('impactmap.fullscreen'));
        zoomGroup.appendChild(zoomOutButton);
        zoomGroup.appendChild(fitButton);
        zoomGroup.appendChild(zoomInButton);
        zoomGroup.appendChild(fullscreenButton);
        fullscreenButton.hidden = typeof fullscreenSurface.requestFullscreen !== 'function';
        toolbar.appendChild(zoomGroup);

        var layerSelect = createElement('select', 'form-select impact-map-layer-select');
        layerSelect.setAttribute('aria-label', t('impactmap.layer.jump'));
        toolbar.appendChild(layerSelect);
        layerSelect.addEventListener('change', function () {
            if (layerSelect.value) diagram.frameLayer(layerSelect.value);
        });

        var status = createElement('div', 'impact-map-status');
        status.setAttribute('role', 'status');
        status.setAttribute('aria-live', 'polite');
        toolbar.appendChild(status);

        function updateLayers(layers) {
            var layerKey = JSON.stringify(layers.map(function (layer) { return [layer.sheet, layer.label]; }));
            if (layerKey === listedLayers) return;
            listedLayers = layerKey;
            var previous = layerSelect.value;
            layerSelect.replaceChildren();
            var placeholder = createElement('option', '', t('impactmap.layer.jump'));
            placeholder.value = '';
            layerSelect.appendChild(placeholder);
            layers.forEach(function (layer) {
                var option = createElement('option', '', layer.label);
                option.value = layer.sheet;
                layerSelect.appendChild(option);
            });
            layerSelect.value = layers.some(function (layer) { return layer.sheet === previous; }) ? previous : '';
            layerSelect.disabled = !layers.length;
        }

        function updateStatus(currentView, normalizedNodes) {
            if (!currentView.model) return;
            var matches = currentView.matches;
            if (currentView.state.searchQuery.trim()) {
                var visibleMatchCount = matches.filter(function (id) {
                    return currentView.model.nodeIds.has(id);
                }).length;
                status.textContent = t('impactmap.status.search', matches.length, visibleMatchCount);
            } else {
                status.textContent = t(
                    'impactmap.status.visible',
                    resultNodeCount(currentView.model.nodes),
                    resultNodeCount(normalizedNodes),
                    currentView.model.edges.length
                );
            }
            if (currentView.model.omitted > 0) {
                status.textContent += ' ' + t('impactmap.status.omitted', currentView.model.omitted) + ' '
                    + t('impactmap.status.limit', MAX_VISIBLE_NODES);
            }
            if (currentView.model.nodes.some(function (node) { return node.displayOnlyOrigin; })) {
                status.textContent += ' ' + t('impactmap.explorer.origin.note');
            }
        }

        function updateModeButtons(state) {
            overviewButton.setAttribute('aria-pressed', state.mode === 'overview' ? 'true' : 'false');
            focusButton.setAttribute('aria-pressed', state.mode === 'focus' ? 'true' : 'false');
            focusButton.disabled = !state.selectedNodeId;
            var label = t(state.mode === 'focus' ? 'impactmap.unfocus' : 'impactmap.focus');
            focusButton.querySelector('.impact-map-button-label').textContent = label;
            focusButton.title = label;
            focusButton.setAttribute('aria-label', label);
        }

        searchInput.addEventListener('input', function () {
            diagram.setSearch(searchInput.value);
        });
        searchInput.addEventListener('keydown', function (event) {
            if (event.key === 'Escape') {
                diagram.setSearch('');
                return;
            }
            if (event.key !== 'Enter') return;
            var matches = diagram.matchingNodeIds();
            if (matches.length === 0) return;
            var hidden = !diagram.getModel().nodeIds.has(matches[0]);
            diagram.select(matches[0], null, { center: true, reveal: true });
            if (hidden) status.textContent += ' ' + t('impactmap.search.hidden');
        });
        clearSearch.addEventListener('click', function () {
            diagram.setSearch('');
            searchInput.focus();
        });
        contextCheckbox.addEventListener('change', function () {
            diagram.setContext(contextCheckbox.checked);
        });
        overviewButton.addEventListener('click', function () { diagram.unfocus(); });
        focusButton.addEventListener('click', function () {
            if (!diagram.getState().selectedNodeId) {
                status.textContent = t('impactmap.focus.empty');
                return;
            }
            if (diagram.getState().mode === 'focus') diagram.unfocus();
            else diagram.focus();
        });
        zoomInButton.addEventListener('click', function () { diagram.zoom(1.25); });
        zoomOutButton.addEventListener('click', function () { diagram.zoom(0.8); });
        fitButton.addEventListener('click', function () { diagram.fit(); });
        fullscreenButton.addEventListener('click', function () {
            if (document.fullscreenElement === fullscreenSurface) {
                document.exitFullscreen();
            } else if (fullscreenSurface.requestFullscreen) {
                fullscreenSurface.requestFullscreen();
            }
        });

        var wasFullscreen = false;
        function onFullscreenChange() {
            var full = document.fullscreenElement === fullscreenSurface;
            fullscreenButton.title = full ? t('impactmap.exit.fullscreen') : t('impactmap.fullscreen');
            fullscreenButton.setAttribute('aria-label', fullscreenButton.title);
            if (isActive() && (full || wasFullscreen)) diagram.fit({initial: true});
            wasFullscreen = full;
        }
        document.addEventListener('fullscreenchange', onFullscreenChange);

        function update(view, normalizedNodes) {
            updateLayers(view.model.layers);
            contextCheckbox.checked = view.state.showContext;
            if (searchInput.value !== view.state.searchQuery) searchInput.value = view.state.searchQuery;
            clearSearch.hidden = !view.state.searchQuery;
            updateModeButtons(view.state);
            updateStatus(view, normalizedNodes);
        }

        return {toolbar, update, destroy: () => document.removeEventListener('fullscreenchange', onFullscreenChange)};
    }

    function createNodeSelector(profile, diagram) {
        var inspectLabel = createElement('label', 'impact-map-inspect');
        inspectLabel.appendChild(createElement('span', '', t('impactmap.inspect')));
        var inspect = createElement('select', 'form-select impact-map-inspect-select');
        inspectLabel.appendChild(inspect);
        var listedChoices = null;
        var inspectedId = null;
        inspect.addEventListener('change', function () {
            inspectedId = inspect.value || null;
            diagram.select(inspectedId, null, {center: false, reveal: true});
        });

        function selectRelatedNode(nodeId) {
            var reading = inspectedId !== null;
            if (reading) inspectedId = nodeId;
            diagram.select(nodeId, null, { center: !reading, reveal: true });
            if (reading) inspect.focus({preventScroll: true});
        }

        function update(view) {
            var choices = view.model.nodes.slice().sort(profile.rank).map(function (node) {
                return [node.id, profile.choice(node)];
            });
            var listKey = JSON.stringify(choices);
            if (listKey !== listedChoices) {
                listedChoices = listKey;
                inspect.replaceChildren();
                var placeholder = createElement('option', '', '—');
                placeholder.value = '';
                inspect.appendChild(placeholder);
                choices.forEach(function (choice) {
                    var option = createElement('option', '', choice[1]);
                    option.value = choice[0];
                    inspect.appendChild(option);
                });
            }
            inspect.value = view.state.selectedNodeId || '';
            if (inspectedId !== view.state.selectedNodeId) inspectedId = null;
        }

        return {inspectLabel, selectRelatedNode, update};
    }

    function renderImpactMap(container, nodes, edges, options) {
        options = options || {};
        if (!container) return null;
        const profile = profileFor(options);
        const { candidate: preview, explorer, rank, aria: ariaKey } = profile;

        if (typeof container.__taxonomyImpactMapCleanup === 'function') {
            container.__taxonomyImpactMapCleanup();
        }
        container.replaceChildren();

        if (typeof window.d3 === 'undefined') {
            container.appendChild(createElement('div', 'impact-map-empty', t('impactmap.unavailable')));
            return null;
        }

        var normalizedNodes = normalizeNodes(nodes, options), slotNodes = getSlotNodes(options.layoutNodes);
        if (!preview && normalizedNodes.length === 0) {
            container.appendChild(createElement('div', 'impact-map-empty', t('impactmap.empty')));
            return null;
        }

        var nodeById = new Map(normalizedNodes.map(function (node) { return [node.id, node]; }));
        var normalizedEdges = normalizeEdges(edges, nodeById, options);
        var slots = preview ? { columns: new Map(), rows: new Map() } : null;
        var active = options.active !== false, pending = true, initialFitRequested = false, destroyed = false;
        var instanceId = 'taxonomy-impact-map-' + (++instanceSequence);
        var diagram = null;
        var currentView = null;
        let fitIfUnchanged = false, userControlled = false;

        var publishedSelection = null;
        var root = createElement('section', 'impact-map-workbench' + profile.className);
        root.setAttribute('aria-labelledby', instanceId + '-title');
        root.dataset.impactMapInstance = instanceId;
        var fullscreenSurface = options.fullscreenSurface || root;
        const updateSummary = createSummary(root, profile, options, instanceId);

        var canvas = createElement('div', 'impact-map-canvas');
        var svg = diagramApi.element('svg', {
            'role': 'group',
            'aria-label': t(ariaKey, normalizedNodes.length, 0),
            'tabindex': '0'
        });
        canvas.appendChild(svg);

        var details = createElement('div', 'impact-map-details is-empty');
        details.setAttribute('aria-live', 'polite');
        if (profile.evidence) details.setAttribute('tabindex', '-1');
        // In the live editor the model is the primary keyboard and visual target.
        var reasonLink;
        if (preview) {
            root.appendChild(canvas);
            details.id = instanceId + '-reasons';
            const strip = createElement('div', 'impact-map-reason-strip');
            const help = createElement('span', '', t('analysis.preview.reason.legend'));
            reasonLink = createElement('button', 'btn btn-link btn-sm');
            reasonLink.type = 'button';
            reasonLink.setAttribute('aria-controls', details.id);
            reasonLink.addEventListener('click', function () {
                details.focus({preventScroll: true});
                details.scrollIntoView({block: 'start'});
            });
            strip.appendChild(reasonLink);
            strip.appendChild(help);
            root.appendChild(strip);
        }
        function getSlotNodes(layoutNodes) {
            if (!preview || !Array.isArray(layoutNodes)) return normalizedNodes;
            var all = normalizeNodes(layoutNodes, options);
            var known = new Set(all.map(function (node) { return node.id; }));
            return all.concat(normalizedNodes.filter(function (node) { return !known.has(node.id); }));
        }

        function onDiagramChange(view) {
            var sameSelection = currentView && currentView.state.selectedNodeId === view.state.selectedNodeId
                && currentView.state.selectedEdgeId === view.state.selectedEdgeId;
            var focusedAction = sameSelection && details.contains(document.activeElement)
                ? document.activeElement.dataset.impactMapAction : null;
            currentView = view;
            updateSummary(view.model);
            controls.update(view, normalizedNodes);
            selector.update(view);
            if (reasonLink) {
                const edge = view.state.selectedEdgeId && normalizedEdges.find(item => item.id === view.state.selectedEdgeId);
                const name = view.state.selectedNodeId || (edge && edge.source + directionArrow(edge) + edge.target);
                reasonLink.hidden = !name;
                reasonLink.textContent = name ? t('analysis.preview.reason.showFor', name) : '';
            }
            renderDetails({profile, details, options, diagram, selectRelatedNode: selector.selectRelatedNode, nodeById, currentView});
            if (focusedAction) {
                var replacement = Array.from(details.querySelectorAll('button')).find(function (button) {
                    return button.dataset.impactMapAction === focusedAction;
                });
                replacement?.focus({preventScroll: true});
            }
            svg.setAttribute('aria-label', t(ariaKey, view.model.nodes.length, view.model.layers.length));
            if (profile.publish && publishedSelection !== view.state.selectedNodeId) {
                publishedSelection = view.state.selectedNodeId;
                profile.publish(publishedSelection);
            }
        }

        diagram = diagramApi.create(svg, {
            container: canvas,
            prefix: 'impact-map',
            presentation: { viewportClass: 'impact-map-viewport', selectedClass: 'is-selected', edgeLabelLimit: 14,
                highlightNeighbors: true, edgeCaptionSize: 9, minimumEdgeCaptionPixels: 8 },
            viewport: { minimumWidth: 320, minimumHeight: 300, fallbackWidth: 900, fallbackHeight: 540,
                minimumScale: 0.01, maximumScale: 2.8, fitPadding: 34, fitMaximumScale: 1.25,
                extendMinimumForFit: true, readableTitlePixels: 12, refitOnResize: profile.refitOnResize === true },
            behavior: { focus: 'neighbors', clearOnBackground: true, readableNavigation: true },
            limits: { modelNodes: MAX_VISIBLE_NODES, suggestions: 32, retainSelectedEdge: Boolean(profile.evidence) },
            rankNodes: rank,
            layout: function (model) { return layoutScene(model, slots, explorer, profile); },
            onChange: onDiagramChange,
            onFitState: function (value, scale) {
                userControlled = value === 'user-controlled';
                root.dataset.fitState = value;
                if (Number.isFinite(scale)) root.dataset.fitScale = scale.toFixed(6);
            },
            onRegion: options.onRegion,
            onSuggestion: options.onSuggestion
        });
        const controls = createToolbar(profile, diagram, fullscreenSurface, () => active);
        const selector = createNodeSelector(profile, diagram);
        root.appendChild(controls.toolbar);
        root.appendChild(selector.inspectLabel);
        if (!preview) root.appendChild(canvas);
        root.appendChild(details);
        container.appendChild(root);
        container.__taxonomyImpactMapDiagram = diagram;
        function destroy() {
            if (destroyed) return;
            destroyed = true;
            diagram.destroy();
            controls.destroy();
            root.remove();
            delete container.__taxonomyImpactMapDiagram;
            delete container.__taxonomyImpactMapCleanup;
        }
        function renderPending() {
            // Empty preview snapshots clear selection even while the pane is hidden.
            if (!pending || (!active && (!preview || normalizedNodes.length))) return;
            pending = false;
            if (slots) {
                var layers = groupLayers(slotNodes);
                assignSlots(layers.map(function (layer) { return layer.sheet; }), slots.columns);
                for (var sheet of slots.rows.keys()) if (!slots.columns.has(sheet)) slots.rows.delete(sheet);
                layers.forEach(function (layer) {
                    if (!slots.rows.has(layer.sheet)) slots.rows.set(layer.sheet, new Map());
                    var ids = layer.nodes.sort(orderPreviewNodes).map(function (node) { return node.id; });
                    assignSlots(ids, slots.rows.get(layer.sheet));
                });
            }
            // Capture intent before render can drop a selection that has disappeared.
            const state = currentView?.state;
            const canRefit = fitIfUnchanged && !userControlled && state?.mode === 'overview'
                && !state.selectedNodeId && !state.selectedEdgeId && !state.searchQuery;
            fitIfUnchanged = false;
            diagram.render({ nodes: normalizedNodes, edges: normalizedEdges });
            if ((!initialFitRequested || canRefit) && normalizedNodes.length && active) {
                initialFitRequested = true;
                diagram.fit({initial: true});
            }
        }
        function update(nextNodes, nextEdges, settings) {
            if (destroyed) return;
            fitIfUnchanged = settings?.fitIfUnchanged === true;
            normalizedNodes = normalizeNodes(nextNodes, options);
            slotNodes = getSlotNodes(settings?.layoutNodes);
            nodeById = new Map(normalizedNodes.map(function (node) { return [node.id, node]; }));
            normalizedEdges = normalizeEdges(nextEdges, nodeById, options);
            pending = true;
            renderPending();
        }
        function setActive(value) {
            if (destroyed || Boolean(value) === active) return;
            active = Boolean(value);
            diagram.setActive(active);
            renderPending();
        }
        container.__taxonomyImpactMapCleanup = destroy;
        if (!active) diagram.setActive(false);
        renderPending();
        return { diagram: diagram, update: update, destroy: destroy, setActive: setActive };
    }

    window.TaxonomyImpactMap = Object.freeze({
        render: renderImpactMap,
        candidateProfile,
        normalizeNodes: normalizeNodes,
        normalizeEdges: normalizeEdges,
        buildLayout: buildLayout,
        layoutScene: layoutScene,
        visibleModel: visibleModel,
        calculateFitTransform: diagramApi.calculateFitTransform,
        shouldMuteEdge: diagramApi.shouldMuteEdge,
        shouldMuteNode: diagramApi.shouldMuteNode,
        shouldClearSelectionFromClick: diagramApi.shouldClearSelectionFromClick
    });
}());
