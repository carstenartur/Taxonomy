/* Move a single preview between hosts without losing the selection, caret or viewport. */
(function () {
    'use strict';

    // Keep the original graph, including its event handlers and camera, throughout review.
    function installFocus(byId, input, panel, graph) {
        if (!graph || !input.after || !document.createElement || !byId('analysisPreviewResults')) return;
        const de = () => (window.TaxonomyI18n?.getLocale?.() || document.documentElement.lang || '').startsWith('de');
        const label = (a,b) => de() ? a : b;
        function make(tag, id, parent) {
            const node = document.createElement(tag);
            node.id = id;
            if (tag === 'button') node.type = 'button';
            parent?.append(node);
            return node;
        }
        const strip = make('div','analysisFocusStrip');
        strip.hidden = true;
        input.after(strip);
        const summary = make('span','analysisFocusSummary',strip);
        const open = make('button','analysisFocusOpen',strip);
        open.className = 'btn btn-sm btn-outline-primary';
        open.setAttribute('aria-haspopup','dialog');
        const dialog = make('dialog','analysisFocus',document.body);
        dialog.setAttribute('aria-labelledby','analysisFocusTitle');
        const heading = make('strong','analysisFocusTitle',dialog);
        const close = make('button','analysisFocusClose',dialog);
        close.className = 'btn btn-sm btn-outline-secondary';
        const source = make('div','analysisFocusSource',dialog);
        source.tabIndex = 0;
        source.setAttribute('role','region');
        const canvas = make('div','analysisFocusCanvas',dialog);
        const status = make('div','analysisFocusStatus',dialog);
        status.setAttribute('role','status');
        status.tabIndex = 0;
        const progress = make('progress','analysisFocusMeter',dialog);
        const home = graph.parentNode, marker = document.createComment('live diagram');
        home.insertBefore(marker,graph);
        let operation, sequence = -1, message = '', current = '', closed = false;
        function restore() {
            if (graph.parentNode === canvas) marker.after(graph);
            if (dialog.open) dialog.close();
        }
        function highlight() {
            for (const node of graph.querySelectorAll('[data-node-id]')) {
                node.classList.toggle('analysis-current-source', node.dataset.nodeId === current);
            }
        }
        function render() {
            const visible = panel.open && !panel.hidden && !graph.hidden && !byId('analysisPreviewResults').hidden;
            strip.hidden = !visible;
            if (!visible) restore();
            open.textContent = label('Analyse im Fokus','Focus analysis');
            heading.textContent = label('Architektur und Anforderung','Architecture and requirement');
            close.textContent = label('Zurück','Back');
            source.setAttribute('aria-label',label('Anforderung','Requirement'));
            progress.setAttribute('aria-label',label('Fortschritt der Phase','Phase progress'));
            const value = message || byId('analysisPreviewRefinement')?.textContent.trim()
                || byId('analysisPreviewStatus')?.textContent.trim() || label('Vorschau','Preview');
            if (summary.textContent !== value) summary.textContent = value;
            if (status.textContent !== value) status.textContent = value;
            progress.hidden = !message || !progress.hasAttribute('value');
            highlight();
        }
        function reset() {
            operation = undefined;
            closed = false;
            sequence = -1;
            message = current = '';
            progress.removeAttribute('value');
            restore();
            source.textContent = '';
            render();
        }
        function update({detail:s}) {
            if (!s || !s.operationId || closed || (operation && s.operationId !== operation)) return;
            if (operation === s.operationId && Number.isSafeInteger(s.sequence) && s.sequence <= sequence) return;
            operation = s.operationId;
            sequence = s.sequence ?? -1;
            const r = s.relationProgress, n = s.nodeProgress;
            const done = r ? r.completedSearches : n && n.assessed + (n.excluded || 0);
            const total = r ? r.totalSearches : n?.total;
            const known = Number.isSafeInteger(done) && Number.isSafeInteger(total) && total > 0 && done >= 0 && done <= total;
            const phase = {
                WAITING_RATE_LIMIT:label('Warte auf Anbieter','Waiting for provider'),
                FINALIZING:label('Abschluss','Finalizing')
            }[s.phase];
            const state = {
                COMPLETED:label('Abgeschlossen','Completed'), FAILED:label('Fehlgeschlagen','Failed'),
                CANCELLED:label('Abgebrochen','Cancelled'), CANCELLING:label('Abbruch läuft','Cancelling'),
                QUEUED:label('Eingereiht','Queued')
            }[s.status];
            current = state ? '' : r?.current?.sourceId || s.node || '';
            message = [state || phase, r ? label('Suchaufträge','Search tasks') : n ? label('Knoten','Nodes') : '',
                known ? done + '/' + total : '', Number.isSafeInteger(r?.verifiedRelations)
                    ? label('Geprüfte Beziehungen ','Verified relations ') + r.verifiedRelations : '',
                typeof current === 'string' ? current : ''].filter(Boolean).join(' · ') || label('Analyse läuft','Running');
            if (known && !state) { progress.max = total; progress.value = done; }
            else progress.removeAttribute('value');
            render();
        }
        open.addEventListener('click', () => {
            source.textContent = input.value;
            dialog.showModal();
            canvas.append(graph);
            close.focus();
            render();
        });
        close.addEventListener('click', restore);
        dialog.addEventListener('cancel', restore);
        dialog.addEventListener('close', () => { if (!dialog.open) restore(); });
        input.addEventListener('input',reset);
        for (const name of ['analysis-invalidated','analysis-draft-reset','analysis-text-restored','analysis-cancelled'])
            document.addEventListener('taxonomy:' + name,reset);
        document.addEventListener('taxonomy:repository-context-changed', e => { if (e.detail?.selectionChanged) reset(); });
        document.addEventListener('taxonomy:analysis-progress',update);
        document.addEventListener('taxonomy:analysis-focus-state', e => {
            if (operation && e.detail.id !== operation && !e.detail.start) return;
            operation = e.detail.id;
            closed = Boolean(e.detail.finished);
            if (e.detail.start) sequence = -1;
            message = e.detail.message;
            current = '';
            progress.removeAttribute('value');
            render();
        });
        const watcher = new MutationObserver(render);
        for (const el of [panel,byId('analysisPreviewResults'),graph])
            watcher.observe(el,{attributes:true,attributeFilter:['hidden','open']});
        for (const el of [byId('analysisPreviewStatus'),byId('analysisPreviewRefinement')])
            if (el) watcher.observe(el,{childList:true,subtree:true,characterData:true});
        new MutationObserver(highlight).observe(graph,{childList:true,subtree:true});
        render();
    }

    function create({byId, panel, input, active}) {
        const previewHome = panel.parentElement, previewNext = panel.nextSibling, workspaceHost = byId('analysisPreviewHost');
        const inlineHost = byId('analysisInlinePreviewHost');
        const cataloguePane = workspaceHost?.closest('.taxonomy-browser-body');
        let catalogueScrollAtOpen = 0;
        const pairedColumns = window.matchMedia?.('(min-width: 992px)');
        const shortEditor = window.matchMedia?.('(max-width: 991.98px) and (max-height: 38rem)');
        let workspaceActive = false, writing = false;
        const graph = byId('analysisPreviewGraph');
        installFocus(byId, input, panel, graph);

        function revealCatalogueSurface(target) {
            if (!cataloguePane || !target || panel.parentElement !== workspaceHost) return;
            const offset = target.getBoundingClientRect().top - cataloguePane.getBoundingClientRect().top - cataloguePane.clientTop;
            // A live preview may open above a scrolled catalogue. A chosen catalogue
            // view may already have restored a deeper reading position of its own.
            if (target === workspaceHost ? offset < 0 : offset > 0) cataloguePane.scrollTop += offset;
        }

        function syncWorkspace() {
            if (!workspaceHost || !previewHome) return;
            const enabled = panel.open && !panel.hidden && active();
            const host = enabled && (pairedColumns?.matches === false && inlineHost ? inlineHost : workspaceHost);
            // Move the same view on a breakpoint change. Keep its selection, camera and input caret.
            if (enabled === workspaceActive && (!enabled || panel.parentElement === host)) return;
            const focused = panel.contains(document.activeElement) ? document.activeElement : null;
            const leavingCatalogue = cataloguePane && panel.parentElement === workspaceHost;
            const catalogueTree = byId('taxonomyTree');
            const treeTop = () => catalogueTree.getBoundingClientRect().top - cataloguePane.getBoundingClientRect().top;
            const previousTreeTop = leavingCatalogue ? treeTop() : null;
            if (cataloguePane && host === workspaceHost) catalogueScrollAtOpen = cataloguePane.scrollTop;
            workspaceActive = enabled;
            document.body.classList.toggle('analysis-live-workspace', enabled);
            workspaceHost.hidden = host !== workspaceHost;
            if (inlineHost) inlineHost.hidden = host !== inlineHost;
            if (enabled) {
                host.append(panel);
                if (host === workspaceHost) revealCatalogueSurface(workspaceHost);
            } else previewHome.insertBefore(panel, previewNext?.parentNode === previewHome ? previewNext : null);
            if (leavingCatalogue) {
                if (previousTreeTop > cataloguePane.clientTop + 1) cataloguePane.scrollTop = catalogueScrollAtOpen;
                else cataloguePane.scrollTop += treeTop() - previousTreeTop;
            }
            focused?.focus({preventScroll:true});
        }

        function revealLiveWorkspace() {
            if (!workspaceActive) return;
            const start = pairedColumns?.matches ? workspaceHost : shortEditor?.matches ? input : byId('analysisLiveWorkspace');
            start?.scrollIntoView?.({block:'start', behavior:'instant'});
        }

        function fitVisibleEditor() {
            const viewport = window.visualViewport;
            if (!viewport) return;
            const occluded = workspaceActive && pairedColumns?.matches === false && viewport.scale === 1
                && window.innerHeight - viewport.height > 1 && document.activeElement === input;
            const style = document.body.style;
            if (!occluded) {
                style.removeProperty('--analysis-visual-height');
                return;
            }
            style.setProperty('--analysis-visual-height', viewport.height + 'px');
            const editor = input.getBoundingClientRect();
            const canvas = !graph?.hidden && graph?.querySelector('svg')?.getBoundingClientRect();
            const visible = box => box.top >= viewport.offsetTop && box.bottom <= viewport.offsetTop + viewport.height;
            if (visible(editor) && (!canvas || visible(canvas))) return;
            const top = editor.top - viewport.offsetTop - 8;
            if (Math.abs(top) > 1) window.scrollBy({top, behavior:'instant'});
        }

        function returnToWriting() {
            input.focus({preventScroll:true});
            // This link explicitly brings the editor and diagram back into view.
            input.scrollIntoView({block:'nearest', behavior:'instant'});
            revealLiveWorkspace();
            fitVisibleEditor();
        }

        function revealResults(firstResults) {
            // Bring the first diagram into reach while writing. A toggle, an ordinary
            // focus change, later result updates and deliberate panning keep their viewport.
            if (firstResults && workspaceActive && document.activeElement === input && writing
                    && (!window.visualViewport || window.visualViewport.scale === 1)) {
                const viewport = window.visualViewport;
                const canvas = !graph?.hidden && graph?.querySelector('svg')?.getBoundingClientRect();
                const editor = input.getBoundingClientRect();
                const top = viewport?.offsetTop ?? 0, bottom = top + (viewport?.height ?? window.innerHeight);
                if (canvas && (editor.top < top || editor.bottom > bottom || canvas.top < top || canvas.bottom > bottom)) {
                    if (pairedColumns?.matches === false && window.innerHeight - viewport?.height > 1) fitVisibleEditor();
                    else revealLiveWorkspace();
                }
            }
        }

        function keepOptionInPlace(update) {
            const option = document.activeElement;
            if (!workspaceActive || panel.parentElement !== inlineHost || !option?.matches?.('#analysisRequirementCard input[type="checkbox"]')
                    || !(inlineHost.compareDocumentPosition(option) & Node.DOCUMENT_POSITION_FOLLOWING)) return update();
            const before = option.getBoundingClientRect();
            if (before.bottom <= 0 || before.top >= window.innerHeight) return update();
            // Measure each synchronous update separately. Native scroll anchoring can
            // absorb part of it; scrolling while waiting for the server stays untouched.
            try {
                return update();
            } finally {
                const delta = option.getBoundingClientRect().top - before.top;
                if (document.activeElement === option && Math.abs(delta) >= 1) window.scrollBy({top:delta, behavior:'instant'});
            }
        }

        panel.querySelector?.('.analysis-preview-input-link')?.addEventListener('click', event => {
            event.preventDefault(); returnToWriting();
        });
        byId('diagramViewSelector')?.addEventListener('click', event => {
            if (event.target.closest('button[data-view]')) revealCatalogueSurface(byId('taxonomyTree'));
        });
        input.addEventListener('input', () => { writing = true; });
        // A native caret or scroll anchor can change scrollY after input. Only user
        // interaction cancels bringing the first result into reach while typing.
        for (const event of ['pointerdown', 'wheel', 'touchmove']) {
            window.addEventListener?.(event, () => { writing = false; }, {capture:true, passive:true});
        }
        // Pinch zoom and deliberate page panning remain under the reader's control.
        window.visualViewport?.addEventListener('resize', fitVisibleEditor);
        input.addEventListener('focus', fitVisibleEditor);
        input.addEventListener('blur', () => {
            writing = false;
            document.body.style.removeProperty('--analysis-visual-height');
        });
        pairedColumns?.addEventListener?.('change', syncWorkspace);
        shortEditor?.addEventListener?.('change', event => {
            if (event.matches && workspaceActive && document.activeElement === input) {
                input.scrollIntoView({block:'start', behavior:'instant'});
            }
        });

        return Object.freeze({syncWorkspace, revealLiveWorkspace, returnToWriting, revealResults, keepOptionInPlace});
    }

    window.TaxonomyPreviewWorkspace = Object.freeze({create});
}());
