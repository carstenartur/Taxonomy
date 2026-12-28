// Minimal DOM double for wiring and text checks. Geometry requires a browser.
export function checkPanel(render,profile,input) {
    const doc = {createElement: tag => ({
        tag,ownerDocument:doc,children:[],textContent:'',
        appendChild(el) { this.children.push(el); },
        replaceChildren() { this.children=[]; },
        addEventListener(name,fn) { this[name]=fn; }
    })};
    const walk = el => [el,...el.children.flatMap(walk)];
    const body = doc.createElement('div');
    for (const de of [true,false]) {
        const view = {originalRequirementText:input,includedElements:[
            {nodeCode:'BP-1070',taxonomySheet:'Business Processes'},
            {nodeCode:'BR-1253',taxonomySheet:'BR'}
        ],includedRelationships:[{sourceCode:'BR-1253',targetCode:'BP-1070',relationType:'ASSIGNED_TO',origin:'TAXONOMY_SEED'}]};
        const saved = JSON.stringify(view);
        render(body,view,de,profile);
        const el = walk(body);
        const select = el.find(e=>e.tag==='select');
        if (select?.children.length!==47 || select.value!=='L4' ||
            !el.some(e=>e.href?.endsWith('#page=30')) || !el.some(e=>e.textContent.includes('Einsatzdisposition'))) {
            throw new Error('Review panel references');
        }
        if (!el.some(e=>e.textContent===(de?'Mit diesen Daten nicht entscheidbar':'Inconclusive for this projection')) ||
            el.some(e=>e.textContent.includes('In dieser Projektion fehlt'))) throw new Error('Unsupported L4 status');
        select.value='L2-L3';
        select.change();
        if (!walk(body).some(e=>e.textContent===(de?'Manuell prüfen':'Manual review')) ||
            JSON.stringify(view)!==saved) throw new Error('Manual state or snapshot mutation');
    }
}
