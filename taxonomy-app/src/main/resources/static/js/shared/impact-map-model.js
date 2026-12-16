/* Shape and position architecture nodes and relationships independently of the DOM and SVG renderer. */
(function () {
    'use strict';

    const CARD_WIDTH = 230;
    const CARD_HEIGHT = 86;
    const DENSE_CARD_WIDTH = 206;
    const DENSE_CARD_HEIGHT = 72;
    const NODE_GAP = 18;
    const LAYER_GAP = 68;
    const OUTER_MARGIN = 38;
    const CONTENT_TOP = 62;

    function clamp(value, min, max) {
        return Math.max(min, Math.min(max, value));
    }

    function safeNumber(value, fallback) {
        var number = Number(value);
        return Number.isFinite(number) ? number : fallback;
    }

    function knownNumber(value) { return Number.isFinite(value) ? value : null; }
    function copyEvidence(value) { return value ? Object.freeze(Object.assign({}, value)) : null; }

    function prefixForSheet(sheet) {
        if (!sheet) return '';
        if (/^[A-Z]{2}$/.test(sheet)) return sheet;
        var match = String(sheet).match(/^([A-Z]{2})(?:\b|[-_])/);
        return match ? match[1] : '';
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

    function adaptCandidate(normalized, node, {translate, hitKind}) {
        normalized.localMatchScore = Number.isFinite(node.localMatchScore) ? clamp(node.localMatchScore, 0, 100) : null;
        normalized.assessedRelevance = Number.isFinite(node.assessedRelevance) ? clamp(node.assessedRelevance, 0, 1) : null;
        normalized.assessmentLabel = node.assessmentLabel || '';
        normalized.retrievalProvenance = node.retrievalProvenance || '';
        normalized.previewNode = node;
        normalized.sourceOrder = Number.isFinite(node.sourceOrder) ? node.sourceOrder : Infinity;
        var kind = hitKind(node);
        normalized.matchLabel = kind ? translate('analysis.preview.hit.' + kind) : '';
        normalized.context = kind === 'indirect';
        normalized.anchor = kind === 'direct';
    }

    function recordedScore(value) {
        return Number.isFinite(value) && value >= 0 && value <= 1 ? value : null;
    }

    function adaptAnalysis(normalized, node, translate) {
        const proposed = node.origin === 'FRAGMENT_PROPOSAL';
        if (proposed) normalized.proposalLabel = translate('node.origin.fragment.proposal');
        normalized.relevance = node.relevanceUnrecorded || proposed
            ? null : recordedScore(node.relevance);
    }

    function indexNodes(nodes, options, profile, {translate, responsibleUnit}) {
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
                sheetLabel: String(config.label || sheet || translate('impactmap.layer.unknown')),
                layerOrder: safeNumber(config.order, 99),
                hop: hop,
                anchor: anchor,
                context: !anchor && hop > 0,
                hotspot: hotspots.has(id),
                hotspotReason: String(reasons[id] || ''),
                includedBecause: String(node.includedBecause || node.presenceReason || ''),
                catalogueOrigin: node.catalogueOrigin,
                catalogueTerm: node.catalogueTerm,
                responsibleUnit: node.responsibility && responsibleUnit?.(node.responsibility)
            };
            profile.adapt(normalized, node, originCode);
            normalized.searchText = [normalized.id, normalized.title, normalized.sheetLabel].join(' ');
            if (normalized.responsibleUnit) normalized.searchText += ' ' + normalized.responsibleUnit.name;
            byId.set(id, normalized);
        });
        return byId;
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

    function normalizeAnalysisEdge(edge, source, target, type, index, translate) {
        const proposed = edge.origin === 'FRAGMENT_PROPOSAL';
        const value = {id: 'edge-' + index + '-' + source + '-' + target, source, target, type,
            row: source + '\u0000' + target + '\u0000' + type,
            relevance: edge.relevanceUnrecorded || proposed ? null : recordedScore(edge.propagatedRelevance ?? edge.relevance),
            includedBecause: String(edge.includedBecause || edge.presenceReason || edge.derivationReason || '')};
        if (proposed) value.proposalLabel = translate('relation.origin.fragment.proposal');
        return value;
    }

    function projectEdges(edges, nodeById, profile) {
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
        if (right.relevance !== left.relevance) return (right.relevance ?? -1) - (left.relevance ?? -1);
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

    // Only the active view reserves positions. A queued update in a hidden pane cannot move them.
    function reserveSlots(nodes, slots = {columns: new Map(), rows: new Map()}) {
        const layers = groupLayers(nodes);
        assignSlots(layers.map(layer => layer.sheet), slots.columns);
        for (const sheet of slots.rows.keys()) if (!slots.columns.has(sheet)) slots.rows.delete(sheet);
        for (const layer of layers) {
            if (!slots.rows.has(layer.sheet)) slots.rows.set(layer.sheet, new Map());
            const ids = layer.nodes.sort(orderPreviewNodes).map(node => node.id);
            assignSlots(ids, slots.rows.get(layer.sheet));
        }
        return slots;
    }

    function buildLayout(model, palette, slots, {rank, dense}) {
        var cardWidth = dense ? DENSE_CARD_WIDTH : CARD_WIDTH;
        var cardHeight = dense ? DENSE_CARD_HEIGHT : CARD_HEIGHT;
        var layers = groupLayers(model.nodes);
        if (slots) layers.sort(function (a, b) { return slots.columns.get(a.sheet) - slots.columns.get(b.sheet); });
        var columns = slots && layers.length ? slots.columns.get(layers[layers.length - 1].sheet) + 1 : layers.length;
        var maxRows = 1;
        layers.forEach(function (layer) {
            if (!slots) {
                layer.nodes.sort(rank);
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

    // Visible candidates can be a subset of a larger, stable layout. A changed sheet on a
    // visible node supersedes its earlier reservation, even when the source ID is unchanged.
    function adapter(policy, services) {
        const index = (nodes, options) => indexNodes(nodes, options || {}, policy, services);
        const normalizeEdges = (edges, nodeById) => projectEdges(edges, nodeById, policy);
        function project(input, relationships, options) {
            const nodeById = index(input, options);
            const nodes = Array.from(nodeById.values());
            const edges = normalizeEdges(relationships, nodeById);
            let layoutNodes = nodes;
            if (policy.reserveSlots && Array.isArray(options?.layoutNodes) && options.layoutNodes !== input) {
                const reserved = index(options.layoutNodes, options);
                for (const node of nodes) {
                    if (reserved.get(node.id)?.sheet !== node.sheet) reserved.set(node.id, node);
                }
                layoutNodes = Array.from(reserved.values());
            }
            return {nodes, edges, nodeById, layoutNodes};
        }
        return Object.freeze({
            ...policy, project, normalizeEdges,
            normalizeNodes: (nodes, options) => Array.from(index(nodes, options).values()),
            buildLayout: (model, palette, slots) => buildLayout(model, palette, slots, policy)
        });
    }

    // Translation and catalogue-specific labels belong to the caller. The same candidate
    // adapter serves ranked search hits and scored live results. Each viewer owns its slots.
    function create({translate, hitKind, responsibleUnit}) {
        const services = {translate, hitKind, responsibleUnit};
        return Object.freeze({
            analysis: adapter({
                rank: rankNodes, dense: false,
                adapt: (normalized, node) => adaptAnalysis(normalized, node, translate),
                edge: (edge, source, target, type, index) => normalizeAnalysisEdge(edge, source, target, type, index, translate)
            }, services),
            explorer: adapter({
                rank: rankExplorerNodes, dense: true, explorer: true,
                adapt: adaptExplorer, edge: normalizeExplorerEdge
            }, services),
            candidate: adapter({
                rank: rankPreviewNodes, dense: true, reserveSlots,
                adapt: (normalized, node) => adaptCandidate(normalized, node, services),
                edge: normalizeCandidateEdge
            }, services)
        });
    }

    window.TaxonomyImpactMapModel = Object.freeze({create});
}());
