/**
 * Shared utility and accessibility functions for the Taxonomy UI.
 *
 * Loaded before feature modules so escaping, navigation semantics, application
 * dialogs, code suggestions and dynamic ARIA synchronization are available
 * application-wide.
 */
window.TaxonomyUtils = (function () {
    'use strict';

    function escapeHtml(value) {
        if (!value) return '';
        return String(value)
            .replace(/&/g, '&amp;')
            .replace(/</g, '&lt;')
            .replace(/>/g, '&gt;')
            .replace(/"/g, '&quot;')
            .replace(/'/g, '&#39;');
    }

    function stripHtml(value) {
        if (!value) return '';
        var doc = new DOMParser().parseFromString(String(value), 'text/html');
        return doc.body.textContent || '';
    }

    /** Prefer API metadata; retain the verified root contract for historical trees. */
    function isTaxonomyContainer(node) {
        if (!node) return false;
        if (typeof node.taxonomyContainer === 'boolean') return node.taxonomyContainer;
        return typeof node.code === 'string' && node.code.trim().length > 0 &&
            node.code === node.taxonomyRoot && node.level === 0 &&
            (node.parentCode == null ||
                (typeof node.parentCode === 'string' && node.parentCode.trim().length === 0));
    }

    /** Project top-level containers to their content without changing catalogue evidence. */
    function contentRoots(nodes) {
        var roots = [];
        (nodes || []).forEach(function (node) {
            if (isTaxonomyContainer(node)) {
                (node.children || []).forEach(function (child) { roots.push(child); });
            } else {
                roots.push(node);
            }
        });
        return roots;
    }

    function currentLanguage() {
        return (document.documentElement.lang || 'en').toLowerCase().startsWith('de') ? 'de' : 'en';
    }

    async function copyText(value) {
        var text = value == null ? '' : String(value);
        if (typeof navigator !== 'undefined' && navigator.clipboard && window.isSecureContext) {
            await navigator.clipboard.writeText(text);
            return;
        }
        if (!document.body || typeof document.execCommand !== 'function') {
            throw new Error('Clipboard copy is unavailable');
        }
        var temporary = document.createElement('textarea');
        temporary.value = text;
        temporary.readOnly = true;
        temporary.className = 'position-fixed top-0 start-0 opacity-0';
        document.body.appendChild(temporary);
        try {
            temporary.select();
            if (!document.execCommand('copy')) {
                throw new Error('Clipboard copy failed');
            }
        } finally {
            temporary.remove();
        }
    }

    function loadErgonomicsStyles() {
        if (document.querySelector('link[data-taxonomy-ergonomics]')) return;
        // This known application path needs a prefix even when the context path is /css.
        var basePath = window.TaxonomyI18n?.getBasePath?.() || '';
        var href = basePath + '/css/taxonomy-ergonomics.css';
        // Thymeleaf pages already include the context-aware stylesheet in their head.
        var existing = document.querySelector('link[rel~="stylesheet"][href="' + href + '"]');
        if (existing) {
            existing.dataset.taxonomyErgonomics = 'true';
            return;
        }
        var link = document.createElement('link');
        link.rel = 'stylesheet';
        link.href = href;
        link.dataset.taxonomyErgonomics = 'true';
        document.head.appendChild(link);
    }

    var pendingModalCloses = new WeakMap();

    /** Bootstrap ignores hide() while opening; finish this close intent at its public shown event. */
    function hideModal(element) {
        if (!element || !window.bootstrap?.Modal || !element.classList.contains('show')) return;
        if (pendingModalCloses.has(element)) return;
        var modal = window.bootstrap.Modal.getOrCreateInstance(element);
        function cleanup() {
            element.removeEventListener('shown.bs.modal', afterOpening);
            element.removeEventListener('hide.bs.modal', cleanup);
            element.removeEventListener('hidden.bs.modal', cleanup);
            pendingModalCloses.delete(element);
        }
        function afterOpening() {
            cleanup();
            if (window.bootstrap.Modal.getInstance(element) === modal && element.classList.contains('show')) modal.hide();
        }
        pendingModalCloses.set(element, cleanup);
        element.addEventListener('shown.bs.modal', afterOpening);
        element.addEventListener('hide.bs.modal', cleanup);
        element.addEventListener('hidden.bs.modal', cleanup);
        modal.hide();
    }

    document.addEventListener('shown.bs.modal', function (event) {
        event.target.setAttribute('data-modal-visible', 'true');
    }, true);
    document.addEventListener('hidden.bs.modal', function (event) {
        event.target.setAttribute('data-modal-visible', 'false');
    }, true);
    document.addEventListener('shown.bs.toast', function (event) {
        event.target.setAttribute('data-toast-visible', 'true');
    }, true);
    document.addEventListener('hidden.bs.toast', function (event) {
        event.target.setAttribute('data-toast-visible', 'false');
    }, true);

    function focusCurrentTask() {
        if (typeof window.navigateToPage === 'function') {
            window.navigateToPage('analyze');
        } else {
            document.getElementById('applicationRequirementLink')?.click();
        }
        requestAnimationFrame(function () {
            var nextAction = document.getElementById('taskNextAction');
            var input = document.getElementById('businessText');
            var target = nextAction && !nextAction.disabled ? nextAction : input;
            if (!target) return;
            target.scrollIntoView({ block: 'center', inline: 'nearest' });
            target.focus({ preventScroll: true });
        });
    }

    // ── Responsive task reading and focus order ───────────────────────────
    function installResponsiveTaskOrder() {
        var leftPanel = document.getElementById('leftPanel');
        var rightPanel = document.getElementById('rightPanel');
        if (!leftPanel || !rightPanel || leftPanel.parentElement !== rightPanel.parentElement) return;

        var row = leftPanel.parentElement;
        // Bootstrap's lg columns become the desktop two-column layout at 992px.
        var narrowViewport = window.matchMedia('(max-width: 991.98px)');
        var synchronize = function () {
            var first = narrowViewport.matches ? rightPanel : leftPanel;
            var second = narrowViewport.matches ? leftPanel : rightPanel;
            if (first.nextElementSibling !== second) {
                // Detaching an active ancestor loses native focus/selection and exits fullscreen.
                // Move its sibling instead, preserving the same structural reading order.
                var keepFirst = first.contains(document.fullscreenElement)
                    || (!second.contains(document.fullscreenElement) && first.contains(document.activeElement));
                if (keepFirst) row.insertBefore(second, first.nextSibling);
                else row.insertBefore(first, second);
            }
            row.dataset.taskOrder = narrowViewport.matches ? 'primary-first' : 'reference-first';
        };

        synchronize();
        if (typeof narrowViewport.addEventListener === 'function') {
            narrowViewport.addEventListener('change', synchronize);
        } else {
            narrowViewport.addListener(synchronize);
        }
    }

    // ── Dynamic tree accessibility ────────────────────────────────────────
    function syncTreeItemAccessibility(item) {
        if (!item || item.getAttribute('role') !== 'treeitem') return;
        var score = item.querySelector(':scope > .tax-pct');
        var reason = item.querySelector(':scope > .tax-reason-icon');
        var labelClasses = ['tax-code', 'tax-name', 'taxonomy-responsibility-label', 'tax-pct', 'analysis-coverage-node'];
        // Coverage can arrive before a later score. Follow the actual visible
        // order instead of manufacturing a different spoken label sequence.
        var labels = Array.from(item.children).filter(function (element) {
            return labelClasses.some(function (name) { return element.classList.contains(name); });
        });
        labels.forEach(function (label) {
            if (!label.id) label.id = item.id + '-' + labelClasses.find(function (name) { return label.classList.contains(name); });
        });
        var labelledBy = labels.map(function (label) { return label.id; }).join(' ');
        if (labelledBy && item.getAttribute('aria-labelledby') !== labelledBy) item.setAttribute('aria-labelledby', labelledBy);
        var parts = [];
        if (item.dataset.originalTitle) parts.push(item.dataset.originalTitle);
        if (item.dataset.responsibilityDescription) parts.push(item.dataset.responsibilityDescription);
        if (score) parts.push(item.dataset.scoreDescription
            || (currentLanguage() === 'de' ? 'Relevanz ' : 'Relevance ') + score.textContent.trim());
        if (reason && reason.title) {
            parts.push((currentLanguage() === 'de' ? 'Begründung: ' : 'Reason: ') + reason.title);
        }
        var wrapper = item.parentElement;
        var details = wrapper && wrapper.querySelector(':scope > .tax-node-details');
        var definition = wrapper && wrapper.querySelector(':scope > .tax-description');
        if (details && details.textContent !== parts.join(', ')) details.textContent = parts.join(', ');
        var descriptions = [details && details.textContent ? details.id : '', definition ? definition.id : ''].filter(Boolean).join(' ');
        if (descriptions && item.getAttribute('aria-describedby') !== descriptions) item.setAttribute('aria-describedby', descriptions);
        else if (!descriptions) item.removeAttribute('aria-describedby');
    }

    function syncTreeContainerSemantics(tree) {
        var containsTreeItems = Boolean(tree.querySelector('[role="treeitem"]'));
        // Area headings and tabs surround their own catalogue trees. Giving the
        // outer region a tree role would make those headings invalid tree children.
        var containsInnerWidgets = Boolean(tree.querySelector(
            '[data-taxonomy-container], [role="tree"], [role="tablist"]'));
        var expectedRole = containsTreeItems && !containsInnerWidgets ? 'tree' : 'region';
        if (tree.getAttribute('role') !== expectedRole) tree.setAttribute('role', expectedRole);
        if (containsTreeItems || tree.getAttribute('data-view-rendered')) {
            tree.removeAttribute('aria-busy');
        } else {
            tree.setAttribute('aria-busy', 'true');
        }
    }

    function installTreeAccessibilityObserver() {
        var tree = document.getElementById('taxonomyTree');
        if (!tree || tree.dataset.a11yObserved) return;
        tree.dataset.a11yObserved = 'true';
        var syncAll = function () {
            syncTreeContainerSemantics(tree);
            tree.querySelectorAll('[role="treeitem"]').forEach(syncTreeItemAccessibility);
            refreshNodeCodeSuggestions();
        };
        new MutationObserver(function (mutations) {
            mutations.forEach(function (mutation) {
                var element = mutation.target.nodeType === Node.ELEMENT_NODE
                    ? mutation.target
                    : mutation.target.parentElement;
                var item = element && element.closest ? element.closest('[role="treeitem"]') : null;
                if (item) syncTreeItemAccessibility(item);
                mutation.addedNodes.forEach(function (node) {
                    if (node.nodeType !== Node.ELEMENT_NODE) return;
                    if (node.matches('[role="treeitem"]')) syncTreeItemAccessibility(node);
                    node.querySelectorAll('[role="treeitem"]').forEach(syncTreeItemAccessibility);
                });
            });
            syncTreeContainerSemantics(tree);
            refreshNodeCodeSuggestions();
        }).observe(tree, {
            subtree: true,
            childList: true,
            characterData: true,
            attributes: true,
            attributeFilter: ['title', 'class', 'data-view-rendered']
        });
        document.addEventListener('taxonomy:view-rendered', syncAll);
        syncAll();
    }

    // ── Recognition instead of recall for taxonomy codes ─────────────────
    function ensureNodeCodeDatalist() {
        var list = document.getElementById('taxonomyNodeCodeOptions');
        if (list) return list;
        list = document.createElement('datalist');
        list.id = 'taxonomyNodeCodeOptions';
        document.body.appendChild(list);
        return list;
    }

    function refreshNodeCodeSuggestions() {
        var tree = document.getElementById('taxonomyTree');
        if (!tree) return;
        var entries = new Map();
        tree.querySelectorAll('.tax-node[data-code]').forEach(function (node) {
            var code = node.dataset.code;
            var name = node.querySelector(':scope > .tax-node-header .tax-name');
            if (code) entries.set(code, name ? name.textContent.trim() : '');
        });
        if (!entries.size) return;
        var list = ensureNodeCodeDatalist();
        list.replaceChildren();
        Array.from(entries.entries())
            .sort(function (left, right) { return left[0].localeCompare(right[0]); })
            .forEach(function (entry) {
                var option = document.createElement('option');
                option.value = entry[0];
                option.label = entry[1];
                list.appendChild(option);
            });
        ['newRelSource', 'newRelTarget', 'graphNodeInput'].forEach(function (id) {
            var input = document.getElementById(id);
            if (input) input.setAttribute('list', list.id);
        });
    }

    // ── Accessible application dialogs ────────────────────────────────────
    function ensureDialog() {
        var dialog = document.getElementById('taxonomyAccessibleDialog');
        if (dialog) return dialog;
        dialog = document.createElement('dialog');
        dialog.id = 'taxonomyAccessibleDialog';
        dialog.className = 'taxonomy-accessible-dialog';
        dialog.setAttribute('aria-labelledby', 'taxonomyAccessibleDialogTitle');
        dialog.innerHTML =
            '<form novalidate>' +
            '<h2 id="taxonomyAccessibleDialogTitle" class="h5"></h2>' +
            '<div id="taxonomyAccessibleDialogMessage" class="mb-3"></div>' +
            '<div id="taxonomyAccessibleDialogField" class="mb-3 d-none">' +
            '<label id="taxonomyAccessibleDialogLabel" for="taxonomyAccessibleDialogInput" class="form-label"></label>' +
            '<input id="taxonomyAccessibleDialogInput" class="form-control" type="number" min="0" max="100" step="1">' +
            '<div id="taxonomyAccessibleDialogError" class="text-danger small mt-1" role="alert"></div>' +
            '</div>' +
            '<div class="d-flex justify-content-end gap-2">' +
            '<button id="taxonomyAccessibleDialogCancel" type="button" class="btn btn-outline-secondary"></button>' +
            '<button id="taxonomyAccessibleDialogConfirm" type="submit" class="btn btn-primary"></button>' +
            '</div></form>';
        document.body.appendChild(dialog);
        return dialog;
    }

    function resetDialogHandlers(dialog) {
        var form = dialog.querySelector('form');
        var replacement = form.cloneNode(true);
        form.replaceWith(replacement);
        return replacement;
    }

    function showMessage(message, title) {
        var dialog = ensureDialog();
        var form = resetDialogHandlers(dialog);
        form.querySelector('#taxonomyAccessibleDialogTitle').textContent = title ||
            (currentLanguage() === 'de' ? 'Hinweis' : 'Notice');
        form.querySelector('#taxonomyAccessibleDialogMessage').textContent = String(message || '');
        form.querySelector('#taxonomyAccessibleDialogField').classList.add('d-none');
        form.querySelector('#taxonomyAccessibleDialogCancel').classList.add('d-none');
        var confirm = form.querySelector('#taxonomyAccessibleDialogConfirm');
        confirm.textContent = 'OK';
        form.addEventListener('submit', function (event) {
            event.preventDefault();
            dialog.close('confirm');
        });
        dialog.showModal();
        confirm.focus();
    }

    function requestScore(code) {
        return new Promise(function (resolve) {
            var dialog = ensureDialog();
            var form = resetDialogHandlers(dialog);
            var lang = currentLanguage();
            var input = form.querySelector('#taxonomyAccessibleDialogInput');
            var error = form.querySelector('#taxonomyAccessibleDialogError');
            var cancel = form.querySelector('#taxonomyAccessibleDialogCancel');
            var confirm = form.querySelector('#taxonomyAccessibleDialogConfirm');
            form.querySelector('#taxonomyAccessibleDialogTitle').textContent = lang === 'de'
                ? 'Relevanz manuell setzen' : 'Set relevance manually';
            form.querySelector('#taxonomyAccessibleDialogMessage').textContent = code;
            form.querySelector('#taxonomyAccessibleDialogLabel').textContent = lang === 'de'
                ? 'Relevanzwert von 0 bis 100' : 'Relevance score from 0 to 100';
            form.querySelector('#taxonomyAccessibleDialogField').classList.remove('d-none');
            cancel.classList.remove('d-none');
            cancel.textContent = lang === 'de' ? 'Abbrechen' : 'Cancel';
            confirm.textContent = lang === 'de' ? 'Übernehmen' : 'Apply';
            input.value = '';
            error.textContent = '';

            cancel.addEventListener('click', function () {
                dialog.close('cancel');
                resolve(null);
            }, { once: true });
            form.addEventListener('submit', function (event) {
                event.preventDefault();
                var value = Number.parseInt(input.value, 10);
                if (!Number.isInteger(value) || value < 0 || value > 100) {
                    error.textContent = lang === 'de'
                        ? 'Bitte einen ganzzahligen Wert zwischen 0 und 100 eingeben.'
                        : 'Enter an integer between 0 and 100.';
                    input.setAttribute('aria-invalid', 'true');
                    input.focus();
                    return;
                }
                input.removeAttribute('aria-invalid');
                dialog.close('confirm');
                resolve(value);
            });
            dialog.showModal();
            input.focus();
        });
    }

    function installManualScoreDialog() {
        document.addEventListener('click', function (event) {
            var button = event.target.closest && event.target.closest('.tax-manual-btn');
            if (!button) return;
            event.preventDefault();
            event.stopImmediatePropagation();
            var item = button.closest('.tax-node') || button.closest('[role="treeitem"]');
            var code = item && item.dataset ? item.dataset.code : null;
            if (!code) return;
            requestScore(code).then(function (score) {
                if (score === null) return;
                var state = window.TaxonomyState;
                if (state) {
                    document.dispatchEvent(new CustomEvent('taxonomy:analysis-manual-edit'));
                    state.currentScores = state.currentScores || {};
                    state.currentReasons = state.currentReasons || {};
                    state.currentScores[code] = score;
                    if (state.currentNodeAssessments) delete state.currentNodeAssessments[code];
                    state.currentReasons[code] = currentLanguage() === 'de'
                        ? 'Manuell durch den Benutzer gesetzt'
                        : 'Set manually by the user';
                    state.lastAnalysisReasonLength = null;
                    state.lastAnalysisLanguage = null;
                }
                if (typeof window._renderViewWithCurrentScores === 'function') {
                    window._renderViewWithCurrentScores();
                }
                var status = document.getElementById('a11yStatus');
                if (status) status.textContent = code + ': ' + score + '%';
            });
        }, true);
    }

    /** Move focus within horizontal tabs; native Enter/Space performs activation. */
    function focusTabByKey(event) {
        if (event.altKey || event.ctrlKey || event.metaKey || event.shiftKey
                || !['ArrowLeft', 'ArrowRight', 'Home', 'End'].includes(event.key)) return;
        var list = event.currentTarget.closest('[role="tablist"]');
        if (!list) return;
        var tabs = Array.from(list.querySelectorAll('[role="tab"]')).filter(function (tab) {
            return !tab.disabled && !tab.hidden && tab.getAttribute('aria-disabled') !== 'true';
        });
        var current = tabs.indexOf(event.currentTarget);
        if (current < 0) return;
        var next = event.key === 'Home' ? 0 : event.key === 'End' ? tabs.length - 1
            : (current + (event.key === 'ArrowRight' ? 1 : -1) + tabs.length) % tabs.length;
        event.preventDefault();
        tabs.forEach(function (tab, index) { tab.tabIndex = index === next ? 0 : -1; });
        tabs[next].focus();
    }

    function initializeAccessibilityAndErgonomics() {
        loadErgonomicsStyles();
        installResponsiveTaskOrder();
        installTreeAccessibilityObserver();
        installManualScoreDialog();
        window.alert = function (message) { showMessage(message); };
    }

    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', initializeAccessibilityAndErgonomics);
    } else {
        initializeAccessibilityAndErgonomics();
    }

    return {
        escapeHtml: escapeHtml,
        stripHtml: stripHtml,
        isTaxonomyContainer: isTaxonomyContainer,
        contentRoots: contentRoots,
        copyText: copyText,
        hideModal: hideModal,
        showMessage: showMessage,
        requestScore: requestScore,
        focusTabByKey: focusTabByKey,
        syncTreeItemAccessibility: syncTreeItemAccessibility,
        refreshNodeCodeSuggestions: refreshNodeCodeSuggestions,
        focusCurrentTask: focusCurrentTask
    };
})();
