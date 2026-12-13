/* taxonomy-export.js – Deterministic export adapters for Taxonomy browser views. */
(function () {
    'use strict';

    var t = TaxonomyI18n.t;

    function currentSvg(containerId) {
        var container = document.getElementById(containerId || 'taxonomyTree');
        if (!container) return null;
        var svg = container.querySelector('svg');
        if (!svg && container._canvasRenderer
                && window.TaxonomyViews && window.TaxonomyViews.buildExportSVG) {
            svg = window.TaxonomyViews.buildExportSVG(
                container._canvasData || [],
                container._canvasScores || null,
                { expandAll: true }
            );
        }
        return svg;
    }

    function standaloneSvg(containerId) {
        var source = currentSvg(containerId);
        if (!source) return null;
        var svgNamespace = 'http://www.w3.org/2000/svg';
        var clone = source.cloneNode(true);
        clone.setAttribute('xmlns', svgNamespace);
        var style = document.createElementNS(svgNamespace, 'style');
        style.textContent = [
            'text { font-family: Arial, Helvetica, sans-serif; }',
            '.tv-link, .dm-link { fill: none; }',
            '.tv-node text, .dm-node text { font-size: 12px; }',
            '.dm-rank { font-size: 13px; }'
        ].join('\n');
        clone.insertBefore(style, clone.firstChild);

        // Live diagrams keep area headings outside their SVG. Include that visible
        // context in captures; canvas-generated SVGs already contain these labels.
        var container = document.getElementById(containerId || 'taxonomyTree');
        var includedAreas = new Set(Array.from(source.querySelectorAll('[data-taxonomy-container]'))
            .map(function (heading) { return heading.getAttribute('data-taxonomy-container'); }));
        var headings = container ? Array.from(container.querySelectorAll('.tax-container-heading[data-taxonomy-container]'))
            .filter(function (heading) {
                var code = heading.getAttribute('data-taxonomy-container');
                if (heading.namespaceURI === svgNamespace || includedAreas.has(code)) return false;
                includedAreas.add(code);
                return true;
            }) : [];
        if (!headings.length) return clone;

        var width = dimension(source, 'width', 800);
        var height = dimension(source, 'height', 400);
        var headerHeight = headings.length * 28 + 12;
        var wrapper = document.createElementNS(svgNamespace, 'svg');
        wrapper.setAttribute('xmlns', svgNamespace);
        wrapper.setAttribute('width', width);
        wrapper.setAttribute('height', height + headerHeight);
        wrapper.setAttribute('viewBox', '0 0 ' + width + ' ' + (height + headerHeight));
        headings.forEach(function (heading, index) {
            var label = heading.cloneNode(true);
            var score = label.querySelector('.tax-container-score');
            var scoreText = score ? score.textContent.trim() : '';
            if (score) score.remove();
            var text = document.createElementNS(svgNamespace, 'text');
            text.setAttribute('data-taxonomy-container', heading.getAttribute('data-taxonomy-container'));
            text.setAttribute('x', '20');
            text.setAttribute('y', 20 + index * 28);
            text.setAttribute('font-family', 'Arial, Helvetica, sans-serif');
            text.setAttribute('font-size', '12');
            text.setAttribute('font-weight', 'bold');
            text.setAttribute('fill', '#111');
            text.textContent = label.textContent.trim() + (scoreText ? ' · ' + scoreText : '');
            wrapper.appendChild(text);
        });
        // A nested SVG preserves the source viewBox (including a negative
        // sunburst origin), viewport and existing pan/zoom transforms unchanged.
        clone.setAttribute('x', '0');
        clone.setAttribute('y', headerHeight);
        clone.setAttribute('width', width);
        clone.setAttribute('height', height);
        wrapper.appendChild(clone);
        return wrapper;
    }

    function serializeSvg(svg) {
        return new XMLSerializer().serializeToString(svg);
    }

    function exportSvg(containerId) {
        // An explicit container is a view-level capture. The main Export action is
        // model-level and must not inherit transient zoom, pan, focus or filter state.
        if (containerId) {
            var svg = standaloneSvg(containerId);
            if (!svg) return unavailable('export.no.svg');
            downloadBlob(
                new Blob([serializeSvg(svg)], { type: 'image/svg+xml;charset=utf-8' }),
                'taxonomy-view.svg'
            );
            return true;
        }
        var requirement = document.getElementById('businessText');
        return diagramDownload('/api/diagram/svg', requirement ? requirement.value : '',
            'requirement-architecture.svg', 'text');
    }

    // Canvas drops SVG metadata. Keep the projection/companion note as a UTF-8 PNG iTXt chunk.
    async function rasterDescription(png) {
        const iend = png.size - 12;
        const tail = new Uint8Array(await png.slice(-12).arrayBuffer());
        if (iend < 8 || tail[4] !== 73 || tail[5] !== 69 || tail[6] !== 78 || tail[7] !== 68)
            throw new Error(exportMessage('Invalid PNG data.', 'Ungültige PNG-Daten.'));
        const note = exportMessage('Raster view. Requirement and handoff IDs, selected sequence and source locations are available in the scoped decision report (JSON, CSV, XLSX).',
            'Rasteransicht. IDs der Pflichten und Übergaben, Schrittreihenfolge und Quellstellen sind im zugehörigen Entscheidungsbericht (JSON, CSV, XLSX) enthalten.');
        const encoded = new TextEncoder().encode('Description\0\0\0\0\0' + note);
        const chunk = new Uint8Array(encoded.length + 12);
        const view = new DataView(chunk.buffer);
        view.setUint32(0, encoded.length);
        chunk.set([105, 84, 88, 116], 4);
        chunk.set(encoded, 8);
        let crc = 0xffffffff;
        for (const byte of chunk.subarray(4, chunk.length - 4)) {
            crc ^= byte;
            for (let bit = 0; bit < 8; bit++) crc = (crc >>> 1) ^ ((crc & 1) ? 0xedb88320 : 0);
        }
        view.setUint32(chunk.length - 4, (crc ^ 0xffffffff) >>> 0);
        return new Blob([png.slice(0, iend), chunk, png.slice(iend)], {type:'image/png'});
    }

    function rasterizeSvg(svgText, scaleFactor, filename) {
        var parsed = new DOMParser().parseFromString(svgText, 'image/svg+xml');
        var svg = parsed.documentElement;
        if (!svg || svg.localName !== 'svg' || parsed.querySelector('parsererror')) {
            return Promise.reject(new Error(exportMessage('The architecture SVG is invalid.',
                'Das Architektur-SVG ist ungültig.')));
        }
        var width = dimension(svg, 'width', 800);
        var height = dimension(svg, 'height', 400);
        var resolution = document.getElementById('pngResolution');
        var scale = Number(scaleFactor ?? (resolution ? resolution.value : 2));
        var pixelsWide = Math.ceil(width * scale);
        var pixelsHigh = Math.ceil(height * scale);
        // Keep one RGBA surface within 64 MiB before decoding the SVG or allocating a canvas.
        // Never silently rescale or crop the requested image to fit this budget.
        if (!Number.isFinite(scale) || scale <= 0 || !Number.isSafeInteger(pixelsWide) || !Number.isSafeInteger(pixelsHigh)
                || pixelsWide <= 0 || pixelsHigh <= 0 || pixelsWide > 16384 || pixelsHigh > 16384
                || pixelsWide * pixelsHigh > 16 * 1024 * 1024) {
            return Promise.reject(new Error(exportMessage(
                'The requested PNG dimensions are unsupported. Choose a lower resolution or download the SVG.',
                'Diese PNG-Abmessungen werden nicht unterstützt. Wählen Sie eine geringere Auflösung oder laden Sie das SVG herunter.')));
        }
        var blob = new Blob([svgText], { type: 'image/svg+xml;charset=utf-8' });
        var url = URL.createObjectURL(blob);
        return new Promise(function (resolve, reject) {
            function failed() {
                reject(new Error(exportMessage('PNG conversion failed. Try a lower resolution or download the SVG.',
                    'PNG-Konvertierung fehlgeschlagen. Wählen Sie eine geringere Auflösung oder laden Sie das SVG herunter.')));
            }
            var image = new Image();
            image.onload = function () {
                try {
                    var canvas = document.createElement('canvas');
                    canvas.width = pixelsWide;
                    canvas.height = pixelsHigh;
                    var context = canvas.getContext('2d');
                    if (!context) return failed();
                    context.fillStyle = '#ffffff';
                    context.fillRect(0, 0, canvas.width, canvas.height);
                    context.scale(scale, scale);
                    context.drawImage(image, 0, 0, width, height);
                    canvas.toBlob(function (png) {
                        if (!png) return failed();
                        rasterDescription(png).then(result => { downloadBlob(result, filename); resolve(true); }).catch(reject);
                    }, 'image/png');
                } catch (error) {
                    failed();
                } finally {
                    URL.revokeObjectURL(url);
                }
            };
            image.onerror = function () { URL.revokeObjectURL(url); failed(); };
            image.src = url;
        });
    }

    function exportPng(containerId, scaleFactor) {
        // Explicit callers keep the view-capture contract. The main export button
        // obtains a fresh deterministic full-model SVG from the server first.
        if (containerId) {
            var viewSvg = standaloneSvg(containerId);
            if (!viewSvg) return unavailable('export.no.svg');
            return rasterizeSvg(serializeSvg(viewSvg), scaleFactor, 'taxonomy-view.png')
                .catch(function (error) { return unavailable('export.png.failed', error.message); });
        }
        var requirement = document.getElementById('businessText');
        return diagramDownload(
            '/api/diagram/svg',
            requirement ? requirement.value : '',
            'requirement-architecture.svg',
            'text',
            function (svgText) {
                return rasterizeSvg(svgText, scaleFactor, 'requirement-architecture.png');
            }
        );
    }

    function renderPdf(svg, filename) {
        if (typeof window.jspdf === 'undefined') {
            return Promise.reject(new Error(exportMessage(
                'PDF renderer is unavailable', 'PDF-Renderer ist nicht verfügbar')));
        }
        var PDF = window.jspdf.jsPDF;
        var width = dimension(svg, 'width', 800);
        var height = dimension(svg, 'height', 400);
        var documentPdf = new PDF({
            orientation: width > height ? 'landscape' : 'portrait',
            unit: 'pt',
            format: [width, height]
        });
        if (typeof documentPdf.svg !== 'function') {
            return Promise.reject(new Error(exportMessage(
                'Vector SVG renderer is unavailable', 'Vektor-SVG-Renderer ist nicht verfügbar')));
        }
        return documentPdf.svg(svg, { x: 0, y: 0, width: width, height: height })
            .then(function () { documentPdf.save(filename); return true; });
    }

    function exportPdf(containerId, filename) {
        // The main action exports the accepted model, independent of the visible
        // tab and its temporary pan/zoom. Explicit containers remain view captures.
        if (!containerId && window.TaxonomyState?.currentArchView) {
            var requirement = document.getElementById('businessText');
            // The server paginates wide scenes and appends complete labels and
            // relationship evidence that a browser SVG conversion cannot retain.
            return diagramDownload('/api/diagram/current/pdf', requirement ? requirement.value : '',
                filename || 'requirement-architecture.pdf', 'blob', null,
                { id: 'pdf', contentType: 'application/pdf' });
        }
        var svg = standaloneSvg(containerId || 'taxonomyTree');
        if (!svg) return unavailable('export.no.svg');
        return Promise.resolve().then(function () {
            return renderPdf(svg, filename || 'taxonomy-view.pdf');
        })
            .catch(function (error) {
                return unavailable('export.pdf.failed', error.message);
            });
    }

    function exportCsv(scores, taxonomyData) {
        if (!scores || !taxonomyData) return;
        var paths = {}, names = {}, levels = {}, containers = new Set();
        function visit(node, ancestors, level) {
            names[node.code] = node.name || '';
            if (window.TaxonomyUtils && window.TaxonomyUtils.isTaxonomyContainer
                    && window.TaxonomyUtils.isTaxonomyContainer(node)) containers.add(node.code);
            levels[node.code] = level;
            paths[node.code] = ancestors.concat(node.name ? node.code + ' ' + node.name : node.code);
            (node.children || []).forEach(function (child) {
                visit(child, paths[node.code], level + 1);
            });
        }
        taxonomyData.forEach(function (root) { visit(root, [], 0); });
        var coverage = window.TaxonomyState && window.TaxonomyState.analysisCoverage;
        var scope = window.TaxonomyState && window.TaxonomyState.lastAnalysisScope;
        var scopeFields = [csvField(scope ? (scope.taxonomyRoots?.length ? scope.taxonomyRoots.join(';') : 'ALL') : ''), csvField(scope?.mode || '')];
        function containerField(code) {
            return Object.prototype.hasOwnProperty.call(names, code) ? String(containers.has(code)) : '';
        }
        var rank = 0;
        var lines = ['Rank,Code,Name,Score,Path,Level' + (coverage ? ',Assessment,Subtree,Reason' : '') + ',AnalysisTaxonomies,AnalysisMode,TaxonomyContainer'];
        Object.entries(scores)
            .filter(function (entry) { return Number.isFinite(entry[1]); })
            .sort(function (left, right) { return right[1] - left[1]; })
            .forEach(function (entry) {
                var code = entry[0];
                lines.push([
                    containerField(code) === 'false' ? ++rank : '',
                    csvField(code),
                    csvField(names[code] || ''),
                    entry[1],
                    csvField((paths[code] || []).join(' > ')),
                    levels[code] || 0
                ].concat(coverage ? [coverage.nodes[code]?.state || 'UNKNOWN',
                    coverage.nodes[code]?.descendants || 'UNASSESSED', csvField(coverage.nodes[code]?.reason || '')] : []).concat(scopeFields, containerField(code)).join(','));
            });
        if (coverage) Object.entries(coverage.nodes).forEach(function (entry) {
            var code = entry[0], assessment = entry[1];
            if (Object.prototype.hasOwnProperty.call(scores, code) || assessment.state !== 'UNKNOWN') return;
            lines.push(['', csvField(code), csvField(names[code] || ''), '', csvField((paths[code] || []).join(' > ')),
                levels[code] || 0, 'UNKNOWN', assessment.descendants, csvField(assessment.reason || '')].concat(scopeFields, containerField(code)).join(','));
        });
        downloadBlob(
            new Blob(['\uFEFF' + lines.join('\r\n')], { type: 'text/csv;charset=utf-8' }),
            'taxonomy-scores.csv'
        );
    }

    function exportJson(scores, reasons, businessText, provider) {
        var nodeAssessments = window.TaxonomyState?.currentNodeAssessments || {};
        var hasAssessments = Object.values(nodeAssessments).some(function (claims) {
            return Array.isArray(claims) && claims.length > 0;
        });
        var review = window.TaxonomyDecisionReviewTree?.current(window.TaxonomyState);
        if (!review && (!scores || Object.keys(scores).length === 0) && !hasAssessments && !window.TaxonomyState?.currentRequirementEvidence && !window.TaxonomyState?.currentFunctionalDesign) {
            return unavailable('export.json.no.scores');
        }
        var isCurrent = window.TaxonomyApiClient.captureContext();
        window.ExportApi.scoreExport({
            requirement: window.TaxonomyState?.lastAnalyzedText ?? businessText ?? '',
            scores: scores || {},
            reasons: reasons || {},
            ...(review && {candidateCohortSize: review.candidateCohortSize,
                relationSearchReport: review.relationSearchReport ?? review.architectureView?.relationSearchReport}),
            nodeAssessments: nodeAssessments,
            requirementEvidence: window.TaxonomyState?.currentRequirementEvidence || null,
            functionalDesign: window.TaxonomyState?.currentFunctionalDesign || null,
            siblingAssessmentReviews: window.TaxonomyState?.currentSiblingAssessmentReviews || [],
            provider: provider || '',
            copilot: window.TaxonomyState?.currentCopilot || null,
            modelBinding: window.TaxonomyState?.currentModelBinding || null,
            analysisStatus: window.TaxonomyState?.lastAnalysisStatus || 'UNKNOWN',
            analysisCoverage: window.TaxonomyState?.analysisCoverage || null,
            analysisScope: window.TaxonomyState?.lastAnalysisScope || null,
            analysisReasonLength: window.TaxonomyState?.lastAnalysisReasonLength || null,
            analysisLanguage: window.TaxonomyState?.lastAnalysisLanguage || null,
            rawScores: window.TaxonomyState?.currentRawScores || null,
            analysisOperationId: window.TaxonomyState?.analysisOperationId || null,
            analysisProviderId: window.TaxonomyState?.analysisProviderId || null
        }).then(function (data) {
            if (!isCurrent()) return;
            downloadBlob(
                new Blob([JSON.stringify(data, null, 2)], { type: 'application/json;charset=utf-8' }),
                'taxonomy-scores-' + new Date().toISOString().slice(0, 10) + '.json'
            );
        }).catch(function (error) {
            if (isCurrent() && error.code !== 'ABORTED') unavailable('export.json.failed', error.message);
        });
    }

    function exportVisio(text) {
        return diagramDownload('/api/diagram/visio', text, 'requirement-architecture.vsdx',
            'blob');
    }

    function exportSparx(text) {
        if (diagramExportBusy) return Promise.resolve(false);
        if (!window.confirm(exportMessage(
                'Export an experimental fresh copy for Sparx EA? The ZIP contains XMI and a mapping/loss report. Some relations are labelled associations, not native semantic equivalents. Diagram layout is not included. Existing EA models and synchronization checkpoints are not updated.',
                'Experimentelle neue Kopie für Sparx EA exportieren? Das ZIP enthält XMI und einen Abbildungs-/Verlustbericht. Einige Beziehungen sind beschriftete Assoziationen, keine nativen semantischen Entsprechungen. Diagrammlayout ist nicht enthalten. Vorhandene EA-Modelle und Synchronisationsstände werden nicht aktualisiert.'))) return Promise.resolve(false);
        return diagramDownload('/api/diagram/sparx', text, 'requirement-architecture-sparx.zip', 'blob');
    }

    function exportArchiMate(text) {
        return diagramDownload('/api/diagram/archimate', text, 'requirement-architecture.xml',
            'blob');
    }

    function exportMermaid(text) {
        var recordedLanguage = window.TaxonomyState?.lastAnalysisLanguage;
        var locale = window.TaxonomyContentLanguage?.documentLanguage?.(recordedLanguage) || recordedLanguage;
        var query = locale === 'de' || locale === 'en' ? '?locale=' + locale : '';
        return diagramDownload('/api/diagram/mermaid' + query, text, 'requirement-architecture.mmd',
            'text');
    }

    function exportStructurizrDsl(text) {
        return diagramDownload('/api/diagram/structurizr', text, 'workspace.dsl',
            'blob');
    }

    // Only a tree delivered together with this specific view identifies its historical catalogue.
    var retainedCatalogues = new WeakMap();
    function normalizedCatalogueUuid(value) {
        if (typeof value !== 'string') return null;
        var uuid = value.trim().toLowerCase();
        if (uuid.startsWith('{') && uuid.endsWith('}')) uuid = uuid.slice(1, -1);
        uuid = uuid.replace(/^([0-9a-f]{8})([0-9a-f]{4})([0-9a-f]{4})([0-9a-f]{4})([0-9a-f]{12})$/, '$1-$2-$3-$4-$5');
        if (!/^[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/.test(uuid)
                || uuid === '00000000-0000-0000-0000-000000000000') return null;
        return uuid;
    }
    function retainArchitectureCatalogue(view, tree, binding) {
        if (!view || typeof view !== 'object' || !Array.isArray(tree) || !tree.length) return;
        var byCode = new Map(), byUuid = new Map(), ambiguous = new Set(), visited = new Set();
        var rows = new Map(), repeated = new Set();
        var pending = tree.slice();
        while (pending.length) {
            var node = pending.pop();
            if (!node || visited.has(node)) continue;
            visited.add(node);
            if (Array.isArray(node.children)) node.children.forEach(function (child) { pending.push(child); });
            if (!(node.level > 0) || typeof node.code !== 'string' || !node.code.trim()) continue;
            if (rows.has(node.code)) repeated.add(node.code);
            else rows.set(node.code, {
                taxonomyRoot: node.taxonomyRoot, source: node.source, reference: node.reference,
                nameEn: node.nameEn, nameDe: node.nameDe, descriptionEn: node.descriptionEn, descriptionDe: node.descriptionDe,
                catalogueAliasesEn: Array.isArray(node.catalogueAliasesEn) ? node.catalogueAliasesEn.slice() : undefined,
                catalogueAliasesDe: Array.isArray(node.catalogueAliasesDe) ? node.catalogueAliasesDe.slice() : undefined
            });
            var uuid = normalizedCatalogueUuid(node.uuid);
            if (!uuid) continue;
            if (byCode.has(node.code) && byCode.get(node.code) !== uuid) ambiguous.add(node.code);
            else byCode.set(node.code, uuid);
            if (byUuid.has(uuid) && byUuid.get(uuid) !== node.code) {
                ambiguous.add(node.code);
                ambiguous.add(byUuid.get(uuid));
            } else byUuid.set(uuid, node.code);
        }
        ambiguous.forEach(function (code) { byCode.delete(code); rows.delete(code); });
        repeated.forEach(function (code) { rows.delete(code); });
        var revision = binding?.analysisCatalogueRevision;
        retainedCatalogues.set(view, {uuids:byCode, rows:rows, edition:revision == null ? undefined : 'revision:' + revision});
    }

    function retainedCatalogueElement(element, catalogue) {
        var recorded = catalogue.uuids.get(element.nodeCode);
        var claim = normalizedCatalogueUuid(element.unresolvedCatalogueUuid) || normalizedCatalogueUuid(element.catalogueUuid);
        var conflict = claim && claim !== recorded;
        var row = catalogue.rows.get(element.nodeCode);
        var origin, term;
        if (row && !conflict && (element.taxonomySheet == null || element.taxonomySheet === row.taxonomyRoot)) {
            var source = typeof row.source === 'string' && row.source.trim() ? row.source : undefined;
            var reference = typeof row.reference === 'string' && row.reference.trim() ? row.reference : undefined;
            if (row.descriptionEn || row.descriptionDe || row.catalogueAliasesEn?.length || row.catalogueAliasesDe?.length) {
                term = {nameEn:row.nameEn, nameDe:row.nameDe, descriptionEn:row.descriptionEn,
                    descriptionDe:row.descriptionDe, aliasesEn:row.catalogueAliasesEn, aliasesDe:row.catalogueAliasesDe};
            }
            if (source || reference) origin = {source:source, reference:reference, edition:catalogue.edition};
        }
        return Object.assign({}, element, {
            catalogueUuid: conflict ? undefined : recorded,
            unresolvedCatalogueUuid: conflict ? claim : undefined,
            catalogueOrigin: origin, catalogueTerm: term
        });
    }

    var diagramExportBusy = false;
    var diagramButtons = ['exportVisio', 'exportSparx', 'exportArchiMate', 'exportMermaid', 'exportStructurizr'];

    function exportMessage(english, german) {
        return (document.documentElement.lang || '').toLowerCase().startsWith('de') ? german : english;
    }

    function diagramStatus(message, busy, failed) {
        var status = document.getElementById('diagramExportStatus');
        if (!status) {
            status = document.createElement('div');
            status.id = 'diagramExportStatus';
            status.setAttribute('role', 'status');
            status.setAttribute('aria-live', 'polite');
            var spinner = document.createElement('span');
            spinner.id = 'diagramExportSpinner';
            spinner.className = 'spinner-border spinner-border-sm me-2';
            spinner.setAttribute('aria-hidden', 'true');
            status.appendChild(spinner);
            var label = document.createElement('span');
            label.id = 'diagramExportStatusText';
            status.appendChild(label);
            (document.getElementById('exportGroup') || document.body).appendChild(status);
        }
        status.className = 'alert w-100 mt-2 mb-0 ' + (failed ? 'alert-danger' : busy ? 'alert-info' : 'alert-success');
        status.setAttribute('aria-busy', String(busy));
        document.getElementById('diagramExportSpinner').hidden = !busy;
        document.getElementById('diagramExportStatusText').textContent = message;
        // Keep errors visible even when the export panel is collapsed or on another tab.
        // The established alert bridge supplies persistent, accessible global feedback.
        if (failed) alert(message);
    }

    function validateResponseType(response, filename, descriptor) {
        var type = (response.headers && response.headers.get('Content-Type') || '').split(';')[0].trim().toLowerCase();
        var expected = filename.endsWith('.vsdx') ? ['application/vnd.ms-visio.drawing']
            : filename.endsWith('.zip') ? ['application/zip']
            : filename.endsWith('.svg') ? ['image/svg+xml']
            : filename.endsWith('.pdf') ? ['application/pdf']
            : filename.endsWith('.xml') ? ['application/xml', 'text/xml'] : ['text/plain'];
        if (descriptor) expected = [descriptor.contentType.split(';')[0].trim().toLowerCase()];
        var htmlAttachment = descriptor && type === 'text/html';
        var disposition = response.headers && response.headers.get('Content-Disposition') || '';
        if (response.redirected || expected.indexOf(type) < 0
                || (htmlAttachment && !/^attachment(?:\s*;|\s*$)/i.test(disposition))) {
            throw new Error(exportMessage('The server did not return the requested file format. Sign in again and retry; no file was downloaded.',
                'Der Server hat nicht das angeforderte Dateiformat geliefert. Melden Sie sich erneut an und versuchen Sie es noch einmal; keine Datei wurde heruntergeladen.'));
        }
    }

    // PKWARE APPNOTE 4.3.7 / 4.3.9 / 4.3.12: a directory entry must point
    // to a matching local header and a complete, non-overlapping data range.
    // Only small headers/names/descriptors are read. Payloads are never inflated.
    async function localZipRange(blob, entry, expectedName, directoryOffset) {
        var start = entry.getUint32(42, true);
        var compressed = entry.getUint32(20, true), uncompressed = entry.getUint32(24, true);
        var flags = entry.getUint16(8, true), method = entry.getUint16(10, true), crc = entry.getUint32(16, true);
        if (entry.getUint16(34, true) !== 0 || (flags & 0x2041) !== 0
                || (method !== 0 && method !== 8) || start + 30 > directoryOffset
                || compressed === 0xffffffff || uncompressed === 0xffffffff
                || (method === 0 && compressed !== uncompressed)) return null;
        var header = new DataView(await blob.slice(start, start + 30).arrayBuffer());
        var nameLength = header.getUint16(26, true), extraLength = header.getUint16(28, true);
        var dataStart = start + 30 + nameLength + extraLength, end = dataStart + compressed;
        if (header.getUint32(0, true) !== 0x04034b50 || header.getUint16(6, true) !== flags
                || header.getUint16(8, true) !== method || nameLength !== expectedName.length
                || dataStart > directoryOffset || end > directoryOffset) return null;
        var actualName = new Uint8Array(await blob.slice(start + 30, start + 30 + nameLength).arrayBuffer());
        if (actualName.some(function (byte, index) { return byte !== expectedName[index]; })) return null;
        if (flags & 8) {
            // Streaming writers such as ZipOutputStream put sizes/CRC in a descriptor.
            // Both signed and unsigned descriptors are part of the ZIP specification.
            if (end + 12 > directoryOffset) return null;
            var descriptor = new DataView(await blob.slice(end, Math.min(end + 16, directoryOffset)).arrayBuffer());
            var matches = function (at) {
                return descriptor.byteLength >= at + 12 && descriptor.getUint32(at, true) === crc
                    && descriptor.getUint32(at + 4, true) === compressed && descriptor.getUint32(at + 8, true) === uncompressed;
            };
            if (descriptor.getUint32(0, true) === 0x08074b50 && matches(4)) end += 16;
            else if (matches(0)) end += 12;
            else return null;
            if ((header.getUint32(14, true) !== 0 && header.getUint32(14, true) !== crc)
                    || (header.getUint32(18, true) !== 0 && header.getUint32(18, true) !== compressed)
                    || (header.getUint32(22, true) !== 0 && header.getUint32(22, true) !== uncompressed)) return null;
        } else if (header.getUint32(14, true) !== crc || header.getUint32(18, true) !== compressed
                || header.getUint32(22, true) !== uncompressed) return null;
        return { start: start, end: end, nonempty: compressed > 0 && uncompressed > 0 };
    }

    async function validateDownloadBytes(blob, filename, descriptor) {
        // A transport guard, not a replacement for the server's OPC/schema validation.
        // Read bounded ZIP metadata, never inflate arbitrary archive content.
        var zip = filename.endsWith('.vsdx') || filename.endsWith('.zip');
        var pdf = filename.endsWith('.pdf') || (descriptor &&
            descriptor.contentType.split(';')[0].trim().toLowerCase() === 'application/pdf');
        var invalid = !blob.size;
        if (zip && !invalid) {
            var head = new Uint8Array(await blob.slice(0, 4).arrayBuffer());
            invalid = blob.size < 52 || head[0] !== 0x50 || head[1] !== 0x4b || head[2] !== 3 || head[3] !== 4;
            var tail = new Uint8Array(await blob.slice(-65557).arrayBuffer());
            var end = -1;
            for (var i = tail.length - 22; i >= 0; i--) {
                if (tail[i] === 0x50 && tail[i + 1] === 0x4b && tail[i + 2] === 5 && tail[i + 3] === 6
                        && i + 22 + tail[i + 20] + 256 * tail[i + 21] === tail.length) {
                    end = i; break;
                }
            }
            invalid = invalid || end < 0;
            if (!invalid) {
                var record = new DataView(tail.buffer, tail.byteOffset + end, 22);
                var count = record.getUint16(10, true), length = record.getUint32(12, true), offset = record.getUint32(16, true);
                var endOffset = blob.size - tail.length + end;
                invalid = record.getUint16(4, true) !== 0 || record.getUint16(6, true) !== 0
                    || record.getUint16(8, true) !== count || !count || count > 128
                    || length > 262144 || offset + length !== endOffset;
                if (!invalid) {
                    var directory = new Uint8Array(await blob.slice(offset, offset + length).arrayBuffer());
                    var names = new Map(), ranges = [], cursor = 0;
                    for (var n = 0; n < count && !invalid; n++) {
                        if (cursor + 46 > directory.length) { invalid = true; break; }
                        var entry = new DataView(directory.buffer, directory.byteOffset + cursor);
                        var nameLength = entry.getUint16(28, true);
                        var next = cursor + 46 + nameLength + entry.getUint16(30, true) + entry.getUint16(32, true);
                        invalid = entry.getUint32(0, true) !== 0x02014b50 || !!(entry.getUint16(8, true) & 1)
                            || !nameLength || nameLength > 1024 || next > directory.length;
                        if (invalid) break;
                        var nameBytes = directory.subarray(cursor + 46, cursor + 46 + nameLength);
                        var name = String.fromCharCode.apply(null, nameBytes);
                        var range = await localZipRange(blob, entry, nameBytes, offset);
                        if (names.has(name) || !range) { invalid = true; break; }
                        names.set(name, range.nonempty); ranges.push(range); cursor = next;
                    }
                    var required = filename.endsWith('.vsdx')
                        ? ['[Content_Types].xml', 'visio/document.xml', 'visio/pages/pages.xml']
                        : descriptor && descriptor.id !== 'sparx' ? [] : ['architecture.xmi', 'manifest.json', 'README.txt'];
                    ranges.sort(function (left, right) { return left.start - right.start; });
                    invalid = invalid || cursor !== directory.length || required.some(function (name) { return !names.get(name); })
                        || ranges.some(function (range, index) { return index > 0 && ranges[index - 1].end > range.start; });
                }
            }
        } else if (pdf && !invalid) {
            var signature = await blob.slice(0, 5).text();
            var trailer = await blob.slice(-1024).text();
            invalid = blob.size < 14 || signature !== '%PDF-' || !/%%EOF\s*$/.test(trailer);
        } else if (!invalid) {
            var prefix = (await blob.slice(0, 512).text()).trimStart();
            var declaredHtml = descriptor && descriptor.contentType.split(';')[0].trim().toLowerCase() === 'text/html';
            invalid = !declaredHtml && /^(?:<!doctype\s+html|<html\b|<head\b|<body\b)/i.test(prefix);
        }
        if (invalid) throw new Error(exportMessage('The downloaded file is empty, incomplete or not the requested format. No file was saved.',
            'Die gelieferte Datei ist leer, unvollständig oder nicht im angeforderten Format. Keine Datei wurde gespeichert.'));
    }

    function diagramDownload(url, businessText, filename, responseType, contentHandler, descriptor) {
        if (diagramExportBusy) return Promise.resolve(false);
        var state = window.TaxonomyState;
        if (!state || !state.currentArchView || !Array.isArray(state.currentArchView.includedElements)
                || !state.currentArchView.includedElements.length) {
            diagramStatus(exportMessage('No existing architecture view is available. No new analysis was started.',
                'Keine vorhandene Architekturansicht verfügbar. Es wurde keine neue Analyse gestartet.'), false, true);
            return Promise.resolve(false);
        }
        if (typeof state.lastAnalyzedText !== 'string' || !state.lastAnalyzedText.trim()
                || businessText !== state.lastAnalyzedText) {
            diagramStatus(exportMessage('The analysed text baseline is missing or the requirement has changed. Load the matching analysis before exporting.',
                'Der analysierte Anforderungstext fehlt oder wurde geändert. Laden Sie vor dem Export die passende Analyse.'), false, true);
            return Promise.resolve(false);
        }
        var body;
        try {
            // Freeze exactly the current view at the click, not a later mutable state.
            var exportView = Object.assign({}, state.currentArchView);
            // Legacy working views lack source text. Use the captured analysis baseline,
            // never a later edited textarea; this remains client-provided working data.
            if (/\/(visio|pdf|svg)$/.test(url) && typeof exportView.originalRequirementText !== 'string') {
                exportView.originalRequirementText = state.lastAnalyzedText;
            }
            var catalogue = retainedCatalogues.get(state.currentArchView);
            exportView.includedElements = exportView.includedElements.map(function (element) {
                if (catalogue) element = retainedCatalogueElement(element, catalogue);
                var reason = state.currentReasons?.[element.nodeCode];
                if (typeof reason !== 'string' || !reason.trim()
                        || reason === element.includedBecause || reason === element.presenceReason) return element;
                return Object.assign({}, element, {
                    includedBecause: [element.includedBecause, reason].filter(Boolean).join('\n\n')
                });
            });
            if (state.lastAnalysisStatus && exportView.analysisStatus !== 'PARTIAL') {
                exportView.analysisStatus = state.lastAnalysisStatus;
            }
            if (state.analysisCoverage && !(exportView.analysisCoverage?.failedOrBlockedNodes > 0)) {
                exportView.analysisCoverage = state.analysisCoverage;
            }
            body = JSON.stringify(exportView);
        } catch (error) {
            diagramStatus(exportMessage('The architecture could not be serialized.',
                'Die Architektur konnte nicht serialisiert werden.'), false, true);
            return Promise.resolve(false);
        }
        var controls = diagramButtons.map(function (id) { return document.getElementById(id); })
            .filter(Boolean).map(function (button) { return { button: button, disabled: button.disabled }; });
        controls.forEach(function (control) { control.button.disabled = true; });
        diagramExportBusy = true;
        diagramStatus(exportMessage('Creating file from the existing architecture — no AI analysis…',
            'Datei wird aus der vorhandenen Architektur erstellt — ohne KI-Analyse…'), true, false);
        var isCurrent = window.TaxonomyApiClient.captureContext();
        return Promise.resolve().then(function () {
            return window.ExportApi.diagramResponse(url, body);
        }).then(function (response) {
            validateResponseType(response, filename, descriptor);
            diagramStatus(exportMessage('Receiving architecture file…', 'Architekturdatei wird übertragen…'), true, false);
            return responseType === 'text' ? response.text() : response.blob();
        }).then(async function (content) {
            var blob = content instanceof Blob ? content : new Blob([content], { type: 'text/plain;charset=utf-8' });
            await validateDownloadBytes(blob, filename, descriptor);
            if (!isCurrent()) return false;
            if (contentHandler) {
                await contentHandler(content);
            } else {
                downloadBlob(blob, filename);
            }
            diagramStatus(exportMessage('Download ready. The architecture was kept unchanged.',
                'Download bereitgestellt. Die Architektur blieb unverändert.'), false, false);
            return true;
        }).catch(function (error) {
            if (!isCurrent() || error.code === 'ABORTED') return false;
            diagramStatus(exportMessage('Export failed: ', 'Export fehlgeschlagen: ') + error.message, false, true);
            return false;
        }).finally(function () {
            controls.forEach(function (control) { control.button.disabled = control.disabled; });
            diagramExportBusy = false;
        });
    }

    function exportDot(scores, taxonomyData) {
        if (!taxonomyData || !window.TaxonomyViews || !window.TaxonomyViews.buildDotExport) {
            return unavailable('export.dot.no.data');
        }
        downloadBlob(
            new Blob([window.TaxonomyViews.buildDotExport(taxonomyData, scores || {})],
                { type: 'text/vnd.graphviz;charset=utf-8' }),
            'taxonomy-tree.dot'
        );
    }

    function exportMermaidTree(scores, taxonomyData) {
        if (!taxonomyData || !window.TaxonomyViews || !window.TaxonomyViews.buildMermaidTreeExport) {
            return unavailable('export.mermaid.tree.no.data');
        }
        downloadBlob(
            new Blob([window.TaxonomyViews.buildMermaidTreeExport(taxonomyData, scores || {})],
                { type: 'text/plain;charset=utf-8' }),
            'taxonomy-tree.mmd'
        );
    }

    function unavailable(key, detail) {
        var message;
        try {
            var translated = detail ? t(key, detail) : t(key);
            message = translated === key && detail ? detail : translated;
        } catch (ignored) {
            message = detail || 'The requested export is unavailable.';
        }
        alert(message);
        return false;
    }

    function dimension(svg, attribute, fallback) {
        var value = svg.getAttribute(attribute) || '';
        var explicit = parseFloat(value);
        if (!value.includes('%') && !Number.isNaN(explicit)) return explicit;
        if (svg.viewBox && svg.viewBox.baseVal) {
            var viewBoxValue = attribute === 'width'
                ? svg.viewBox.baseVal.width
                : svg.viewBox.baseVal.height;
            if (viewBoxValue) return viewBoxValue;
        }
        return svg[attribute === 'width' ? 'clientWidth' : 'clientHeight'] || fallback;
    }

    function csvField(value) {
        if (value === null || value === undefined) return '';
        var string = String(value);
        return /[,"\r\n]/.test(string) ? '"' + string.replace(/"/g, '""') + '"' : string;
    }

    function downloadBlob(blob, filename) {
        var url = URL.createObjectURL(blob);
        var anchor = document.createElement('a');
        anchor.href = url;
        anchor.download = filename;
        document.body.appendChild(anchor);
        anchor.click();
        anchor.remove();
        window.setTimeout(function () { URL.revokeObjectURL(url); }, 1000);
    }

    /**
     * Capture PDF clicks before the legacy target listener can execute its old
     * browser-print fallback. The deterministic router above is the sole owner
     * of PDF export semantics.
     */
    function installPdfRouteGuard() {
        document.addEventListener('click', function (event) {
            var target = event.target instanceof Element
                ? event.target.closest('#exportPdf')
                : null;
            if (!target) return;
            event.preventDefault();
            event.stopImmediatePropagation();
            exportPdf();
        }, true);
    }

    window.TaxonomyExport = Object.freeze({
        retainArchitectureCatalogue: retainArchitectureCatalogue,
        exportSvg: exportSvg,
        exportPng: exportPng,
        exportPdf: exportPdf,
        exportCsv: exportCsv,
        exportVisio: exportVisio,
        exportSparx: exportSparx,
        exportArchiMate: exportArchiMate,
        exportMermaid: exportMermaid,
        exportStructurizrDsl: exportStructurizrDsl,
        exportJson: exportJson,
        exportDot: exportDot,
        exportMermaidTree: exportMermaidTree,
        refreshCapabilities: refreshCapabilities
    });

    function installSparxExportButton() {
        var reference = document.getElementById('exportVisio');
        if (!reference) return;
        var button = document.getElementById('exportSparx');
        var created = !button;
        if (created) {
            button = document.createElement('button');
            button.id = 'exportSparx'; button.setAttribute('data-taxonomy-format', 'sparx'); button.type = 'button'; button.className = 'btn btn-outline-info';
            reference.insertAdjacentElement('afterend', button);
            // Existing templates have no legacy listener for this new button.
            button.addEventListener('click', function () {
                if (reference.disabled || button.disabled || diagramExportBusy) return;
                var requirement = document.getElementById('businessText');
                exportSparx(requirement ? requirement.value : '');
            });
            var enabled = function () { button.disabled = reference.disabled; };
            enabled();
            new MutationObserver(enabled).observe(reference, { attributes: true, attributeFilter: ['disabled'] });
        }
        button.textContent = exportMessage('Sparx EA / XMI (copy, experimental)', 'Sparx EA / XMI (Kopie, experimentell)');
        button.title = exportMessage('XMI + mapping report. Not a synchronization checkpoint or EA diagram export.',
            'XMI + Abbildungsbericht. Kein Synchronisationsstand und kein EA-Diagrammexport.');
        // Accent-border colors are not necessarily readable foreground colors.
        diagramButtons.forEach(function (id) {
            var control = document.getElementById(id);
            if (!control) return;
            var colors = {
                '--bs-btn-color': 'var(--bs-body-color)',
                '--bs-btn-border-color': 'var(--bs-secondary-color)',
                '--bs-btn-hover-color': 'var(--bs-body-bg)',
                '--bs-btn-hover-bg': 'var(--bs-body-color)',
                '--bs-btn-hover-border-color': 'var(--bs-body-color)',
                '--bs-btn-active-color': 'var(--bs-body-bg)',
                '--bs-btn-active-bg': 'var(--bs-body-color)'
            };
            Object.keys(colors).forEach(function (key) { control.style.setProperty(key, colors[key]); });
        });
    }

    var capabilityGeneration = 0;
    async function refreshCapabilities() {
        if (!window.TaxonomyCapabilities || !document.querySelectorAll) return;
        var generation = ++capabilityGeneration;
        var controls = Array.from(document.querySelectorAll('[data-taxonomy-format]'));
        var existing = document.getElementById('pluginFormatChoice');
        if (existing) { if (existing._capabilityObserver) existing._capabilityObserver.disconnect(); existing.remove(); }
        controls.forEach(function (control) { control.hidden = true; });
        try {
            var capabilities = await window.TaxonomyCapabilities.load();
            if (generation !== capabilityGeneration) return;
            var formats = new Map(capabilities.exports.map(function (value) { return [value.id, value]; }));
            controls.forEach(function (control) {
                var id = control.getAttribute('data-taxonomy-format'); control.hidden = !formats.has(id); formats.delete(id);
            });
            document.querySelectorAll('[data-taxonomy-feature]').forEach(function (control) {
                const required = control.getAttribute('data-taxonomy-feature').split(/\s+/);
                control.hidden = !required.every(id => capabilities.features.includes(id));
            });
            var reference = document.getElementById('exportVisio');
            if (!formats.size || !reference) return;
            // New formats share one contextual selector, rather than adding a button per plugin.
            var group = document.createElement('span'); group.id = 'pluginFormatChoice'; group.className = 'd-inline-flex gap-2 align-items-center';
            var label = document.createElement('label'); label.textContent = exportMessage('Additional format', 'Weiteres Format');
            var select = document.createElement('select'); select.className = 'form-select form-select-sm';
            select.setAttribute('aria-label', label.textContent);
            formats.forEach(function (format) { var option = document.createElement('option'); option.value = format.id; option.textContent = format.displayName; select.appendChild(option); });
            label.appendChild(select); group.appendChild(label);
            var download = document.createElement('button'); download.type = 'button'; download.className = 'btn btn-outline-secondary';
            download.textContent = exportMessage('Download', 'Herunterladen'); download.disabled = reference.disabled;
            var observer = new MutationObserver(function () { download.disabled = reference.disabled; });
            observer.observe(reference, {attributes:true, attributeFilter:['disabled']});
            group.appendChild(download); reference.parentNode.appendChild(group);
            download.addEventListener('click', function () {
                var format = formats.get(select.value); if (!format || download.disabled) return;
                var requirement = document.getElementById('businessText');
                return diagramDownload('/api/diagram/current/' + encodeURIComponent(format.id), requirement ? requirement.value : '',
                    'requirement-architecture.' + format.fileExtension, 'blob', null, format);
            });
            group._capabilityObserver = observer;
        } catch (failure) {
            if (generation !== capabilityGeneration || failure?.code === 'ABORTED'
                    || failure?.status === 401 || failure?.status === 403) return;
            diagramStatus(exportMessage('Available formats could not be loaded. Reopen Export to retry.',
                'Verfügbare Formate konnten nicht geladen werden. Öffnen Sie Export erneut.'), false, true);
        }
    }

    installPdfRouteGuard();
    if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', installSparxExportButton, { once: true });
    else if (document.readyState) installSparxExportButton();
    if (document.addEventListener) {
        document.addEventListener('click', function (event) {
            if (event.target.closest && event.target.closest('[data-subtab="arch-export"]')) refreshCapabilities();
        });
        if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', refreshCapabilities, {once:true});
        else if (document.readyState) refreshCapabilities();
    }
}());
