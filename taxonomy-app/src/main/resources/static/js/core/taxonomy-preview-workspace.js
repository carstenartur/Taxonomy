/* Move a single preview between hosts without losing the selection, caret or viewport. */
(function () {
    'use strict';

    function create({byId, panel, input, active}) {
        const previewHome = panel.parentElement, previewNext = panel.nextSibling, workspaceHost = byId('analysisPreviewHost');
        const inlineHost = byId('analysisInlinePreviewHost');
        const cataloguePane = workspaceHost?.closest('.taxonomy-browser-body');
        let catalogueScrollAtOpen = 0;
        const pairedColumns = window.matchMedia?.('(min-width: 992px)');
        const shortEditor = window.matchMedia?.('(max-width: 991.98px) and (max-height: 38rem)');
        let workspaceActive = false, writing = false;
        const graph = byId('analysisPreviewGraph');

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
