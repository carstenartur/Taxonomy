/** CSP-safe state and ARIA synchronization for dynamic Taxonomy UI surfaces. */
window.TaxonomyUiSemantics = (function () {
    'use strict';

    function synchronizeTaxonomyContainer(tree) {
        if (!tree) return;
        var containsTreeItems = Boolean(tree.querySelector('[role="treeitem"]'));
        var containsInnerWidgets = Boolean(tree.querySelector(
            '[data-taxonomy-container], [role="tree"], [role="tablist"]'));
        var expectedRole = containsTreeItems && !containsInnerWidgets ? 'tree' : 'region';
        if (tree.getAttribute('role') !== expectedRole) tree.setAttribute('role', expectedRole);
        if (tree.getAttribute('tabindex') !== '0') tree.setAttribute('tabindex', '0');
        // A completed container view may still have only collapsed headings or an empty state.
        if (containsTreeItems || tree.getAttribute('data-view-rendered')) tree.removeAttribute('aria-busy');
        else tree.setAttribute('aria-busy', 'true');
    }

    function installTaxonomyContainerBridge() {
        var tree = document.getElementById('taxonomyTree');
        if (!tree || tree.dataset.semanticRoleObserved === 'true') return;
        tree.dataset.semanticRoleObserved = 'true';
        synchronizeTaxonomyContainer(tree);
        var observer = new MutationObserver(function () {
            synchronizeTaxonomyContainer(tree);
        });
        observer.observe(tree, {
            childList: true,
            subtree: true,
            attributes: true,
            attributeFilter: ['role', 'tabindex', 'data-view-rendered']
        });
    }

    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', installTaxonomyContainerBridge, { once: true });
    } else {
        installTaxonomyContainerBridge();
    }

    return {
        initialize: installTaxonomyContainerBridge,
        synchronizeTaxonomyContainer: synchronizeTaxonomyContainer
    };
}());
