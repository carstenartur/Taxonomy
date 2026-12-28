// Render exactly the captured findings. Historical data never loads today's profile.
export function show(body, view, de) {
    if (body.isConnected) render(body, view, de);
}

export function render(body, view, de) {
    body.replaceChildren();
    const saved = view.guidance;
    if (!saved?.findings?.length || view.candidateReview ||
            view.relationSearchReport?.policy?.startsWith('candidate-review-')) return;
    const label = (en,german) => de ? german : en;
    function add(parent,tag,text) {
        const element = body.ownerDocument.createElement(tag);
        element.textContent = text;
        parent.appendChild(element);
        return element;
    }
    const statuses = {
        OBSERVED: label('Structural checks met','Strukturmerkmale gefunden'),
        INCONCLUSIVE: label('Inconclusive for this projection','Mit diesen Daten nicht entscheidbar'),
        MANUAL: label('Manual review','Manuell prüfen'),
        GAPS: label('Missing from this projection','In dieser Projektion fehlt')
    };
    const source = (parent,publication,section,pages) => {
        if (!publication) return;
        const page = String(pages ?? '').split('-')[0];
        const text = publication.title + (section ? ' § ' + section : '')
            + (page ? label(' p. ',' S. ') + pages : '');
        if (!/^https:\/\/[a-z0-9.-]+\//i.test(publication.url)) return add(parent,'span',text);
        const link = add(parent,'a',text);
        link.href = publication.url.split('#')[0] + (/^[1-9]\d*$/.test(page) ? '#page=' + page : '');
        link.target = '_blank';
        link.rel = 'noopener noreferrer';
    };
    const refs = saved.references ?? [];
    const publications = saved.publications ?? [];
    const reference = (parent,ref) => {
        source(parent,publications.find(p=>p.id === ref.publication),ref.section,ref.pages);
        if (ref.hint) add(parent,'small',' · ' + ref.hint);
    };
    add(body,'p',label('Full saved analysis. These observations do not certify a model or change ADMBw.',
        'Die Prüfung bezieht sich auf die gesamte gespeicherte Analyse. Sie bestätigt keine Freigabe und ändert das ADMBw-Profil nicht.'));
    const field = add(body,'label',label('Viewpoint ','Sicht '));
    field.className = 'd-block mw-100';
    const select = add(field,'select','');
    select.className = 'form-select mw-100';
    select.style.maxWidth = '100%';
    const key = row => row.scope === 'ANALYSIS' ? row.viewId : row.scope + '/' + row.viewId;
    for (const row of saved.findings) {
        const scope = row.scope === 'FUNCTIONAL_DESIGN' ? label(' · Proposed design',' · Fachlicher Entwurf') : '';
        add(select,'option',row.viewId + ' · ' + row.title + scope).value = key(row);
    }
    const first = saved.findings.find(r=>r.status==='OBSERVED') ??
        saved.findings.find(r=>r.scope==='FUNCTIONAL_DESIGN') ??
        saved.findings.find(r=>r.viewId==='L4') ?? saved.findings[0];
    select.value = key(first);
    const output = add(body,'div','');
    output.className = 'text-break mt-2';
    function update() {
        output.replaceChildren();
        const row = saved.findings.find(f=>key(f)===select.value);
        if (!row) return;
        add(output,'strong',statuses[row.status] ?? row.status);
        if (row.scope === 'FUNCTIONAL_DESIGN') add(output,'p',label(
            'Proposed roles and data transfers do not establish control flow.',
            'Rollenvorschläge und Datenübergaben belegen keinen Kontrollfluss.'));
        if (row.unmapped?.length) add(output,'p',label('Unmapped in this projection','Hier nicht abbildbar')
            + ' · ' + row.unmapped.join(', '));
        if (row.missing?.length) {
            add(output,'p',row.status==='GAPS' ? label('Missing','Fehlend') : label('Still open','Offen'));
            const list = add(output,'ul','');
            for (const gap of row.missing) add(list,'li',gap);
        }
        for (const hit of row.witnesses ?? []) add(output,'p',hit);
        source(add(output,'p',''),publications[0],row.section,row.page);
        for (const ref of refs.filter(r=>r.owner===row.viewId)) reference(add(output,'p',''),ref);
    }
    select.addEventListener('change',update);
    update();
    const more = add(body,'details','');
    more.className = 'text-break mt-2';
    add(more,'summary',label('Evidence, sources and versions','Belege, Quellen und Versionen'));
    for (const ref of refs.filter(r=>r.status!=='guidance')) {
        const term = {supported:'Belegt',context:'Kontext',conflict:'Quellenkonflikt',
            ambiguous:'Mehrdeutig',mismatch:'Fundstelle unpassend'}[ref.status];
        reference(add(more,'p',ref.owner + ' · ' + (de && term || ref.status) + ' · '),ref);
    }
    for (const t of saved.traces ?? []) add(more,'p',t.source + ' → ' + t.relation + ' → ' + t.target
        + ' · ' + t.status + ' · ' + t.origin + ' · ' + t.basis);
    if (saved.suggestedFragments?.length) add(more,'p',label('Proposed building blocks','Vorgeschlagene Bausteine')
        + ' · ' + saved.suggestedFragments.join(', '));
    add(more,'p',[saved.profileId,saved.edition,saved.evaluatorVersion].join(' · '));
    add(more,'p',label('Profile SHA-256','Profil SHA-256') + ' · ' + saved.profileSha256);
    add(more,'p',label('Input SHA-256','Eingabe SHA-256') + ' · ' + saved.inputSha256);
    if (saved.catalogueFingerprint) add(more,'p',label('Catalogue','Katalog') + ' · ' + saved.catalogueFingerprint);
    for (const publication of publications) {
        const p = add(more,'p','');
        source(p,publication);
        add(p,'span',' · ' + publication.edition + ' · ' + (publication.sha256 ||
            label('PDF checksum pending','PDF-Prüfsumme ausstehend')));
    }
}
