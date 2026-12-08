/* One edition and pinpoint per citation, including citations read from historical snapshots. */
(function () {
    'use strict';
    function list(hypothesis) {
        const publications = hypothesis?.publications;
        if (!Array.isArray(publications) || !publications.length) return null;
        const items = document.createElement('ul');
        items.className = 'small ps-3 mb-2';
        for (const publication of publications) {
            if (!publication?.title || !publication.locator) continue;
            const item = document.createElement('li');
            const caption = [publication.title, publication.edition, publication.locator].filter(Boolean).join(' · ');
            let url;
            try { url = new URL(publication.url); } catch { /* Older or imported references may be text only. */ }
            if (url?.protocol === 'https:' && url.hostname && !url.username && !url.password) {
                const link = document.createElement('a');
                link.href = url.href;
                link.target = '_blank';
                link.rel = 'noopener noreferrer';
                link.textContent = caption;
                item.append(link);
            } else {
                item.textContent = caption;
            }
            items.append(item);
        }
        if (!items.childElementCount) return null;
        const section = document.createElement('div');
        const label = document.createElement('strong');
        label.className = 'small';
        label.textContent = window.TaxonomyI18n.t('analysis.preview.publicationEvidence');
        section.append(label, items);
        return section;
    }
    window.TaxonomyCataloguePublications = Object.freeze({list});
}());
