import {sequence} from './sequence.js';
import {fromAnalysis, inspect, lookup} from './model.js';

let bundle;

export async function show(body, view, de) {
    if (!bundle) {
        const response = await fetch(new URL('./naf41.json', import.meta.url));
        if (!response.ok) throw new Error('Missing profile');
        bundle = await response.json();
    }
    if (body.isConnected) render(body, view, de, bundle);
}

export function render(body, view, de, profile) {
    const model = fromAnalysis(profile,view);
    const doc = body.ownerDocument;
    const label = (en,german) => de ? german : en;
    function add(parent,tag,text) {
        const element = doc.createElement(tag);
        element.textContent = text;
        parent.appendChild(element);
        return element;
    }
    body.replaceChildren();
    add(body,'p',label(
        'Structural review of the saved analysis. A gap may reflect missing mappings. No certification or changes to ADMBw.',
        'Strukturprüfung der gespeicherten Analyse. Lücken können durch fehlende Zuordnungen entstehen. Keine Zertifizierung oder Änderung des ADMBw-Profils.'));
    const codes = new Set([...model.nodes.map(n => n.id),...lookup(profile,view.originalRequirementText ?? '')]);
    const related = profile.processes.filter(row => codes.has(row.code));
    if (related.length) {
        add(body,'strong',label('Process references','Prozessquellen'));
        const list = add(body,'ul','');
        for (const ref of related) {
            const item = add(list,'li',ref.code + ' · ' + ref.terms[de?'de':'en'][0] + ' (' + ref.status + ') ');
            for (const loc of ref.citations) {
                const source = profile.publications.find(p => p.id === loc.publication);
                const link = add(item,'a',source.edition + ' § ' + loc.chapter + '/' + loc.section + ' ');
                link.href = source.url + '#page=' + loc.pages.split('-')[0];
                link.target = '_blank';
                link.rel = 'noopener noreferrer';
            }
        }
    }
    if (profile.sequence && view.originalRequirementText) {
        const draft = sequence(view.originalRequirementText,profile.sequence);
        if (draft.nodes.length) {
            const block = add(body,'details','');
            add(block,'summary',label('Separate draft from the wording','Separater Entwurf aus dem Wortlaut'));
            const labels = new Map(draft.nodes.map(node => [node.id,node.label]));
            const list = add(block,'ul','');
            for (const e of draft.edges) {
                add(list,'li',labels.get(e.source) + ' → ' + e.type + ' → ' + labels.get(e.target)
                    + ' (' + label('line ','Zeile ') + e.line + ')');
            }
            if (draft.skipped.length) add(block,'p',label('Unparsed lines ','Nicht ausgewertete Zeilen ') + draft.skipped.join(', '));
        }
    }
    const labelNode = add(body,'label',label('Viewpoint ','Sicht '));
    const select = add(labelNode,'select','');
    select.className = 'form-select';
    for (const v of profile.views) add(select,'option',v.id + ' · ' + v.title).value = v.id;
    select.value = profile.views.find(v => v.id === 'L4')?.id ?? profile.views[0].id;
    const output = add(body,'div','');
    function update() {
        const report = inspect(profile,model,[select.value]);
        const [row] = report.results;
        output.replaceChildren();
        const status = row.status === 'manual' ? label('Manual review','Manuell prüfen')
            : row.status === 'observed' ? label('Structural checks met','Strukturmerkmale gefunden')
            : label('Missing from this projection','In dieser Projektion fehlt');
        add(output,'strong',status);
        const gaps = add(output,'ul','');
        for (const gap of row.missing) add(gaps,'li',gap);
        for (const hit of row.witnesses) add(output,'p',hit.pattern + ' · ' + hit.path.join(' → '));
        add(output,'p',label('Optional','Optional') + ' · ' + (row.optional.join(', ') || '–'));
        for (const entry of row.mappings) {
            add(output,'p',entry.publication + ' § ' + entry.section + ' · ' + entry.hint);
        }
        const excluded = report.omitted.length + report.excluded;
        add(output,'small',profile.name + ' · § ' + row.section + ' · ' + label('p. ','S. ') + row.page
            + ' · ' + label('Excluded items ','Ausgelassene Einträge ') + excluded);
    }
    select.addEventListener('change',update);
    update();
}
