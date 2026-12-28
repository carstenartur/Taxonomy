// Minimal DOM double for wiring and text checks. Geometry requires a browser.
export function checkPanel(render,profile) {
    const doc = {createElement: tag => ({
        tag,ownerDocument:doc,style:{},children:[],textContent:'',
        appendChild(el) { this.children.push(el); },
        replaceChildren() { this.children=[]; },
        addEventListener(name,fn) { this[name]=fn; }
    })};
    const walk = el => [el,...el.children.flatMap(walk)];
    const body = doc.createElement('div');
    for (const de of [true,false]) {
        const view = {guidance:{
            profileId:'naf41',edition:'archived',evaluatorVersion:'v1',
            profileSha256:'c'.repeat(64),inputSha256:'d'.repeat(64),
            publications:[...profile.publications,...['javascript:alert(1)','data:text/plain,blocked','vbscript:msgbox(1)','http://example.invalid/'].map((url,i)=>({id:'bad'+i,url,title:'Blocked'}))],
            references:[{owner:'BP-1070',publication:'naf41',section:'1',pages:'30',status:'context'}],
            findings:profile.views.map(v=>({...v,viewId:v.id,scope:'ANALYSIS',
                status:v.manual?'MANUAL':'INCONCLUSIVE',missing:[],unmapped:[],witnesses:[]}))}};
        const saved = JSON.stringify(view);
        render(body,view,de);
        const el = walk(body);
        const select = el.find(e=>e.tag==='select');
        if (select?.children.length!==47 || select.value!=='L4' ||
            !el.some(e=>e.href?.endsWith('#page=30')) ||
            el.some(e=>e.href && (new URL(e.href).protocol!=='https:' ||
                !profile.publications.some(p=>p.url===e.href.split('#')[0]))) ||
            !el.some(e=>e.textContent.includes('archived'))) throw new Error('Review panel references');
        if (!el.some(e=>e.textContent===(de?'Mit diesen Daten nicht entscheidbar':'Inconclusive for this projection')) ||
            el.some(e=>e.textContent.includes('In dieser Projektion fehlt'))) throw new Error('Unsupported L4 status');
        select.value='L2-L3';
        select.change();
        if (!walk(body).some(e=>e.textContent===(de?'Manuell prüfen':'Manual review')) ||
            JSON.stringify(view)!==saved) throw new Error('Manual state or snapshot mutation');
        view.guidance.findings.push({viewId:'L4',title:'Design',scope:'FUNCTIONAL_DESIGN',
            status:'INCONCLUSIVE',witnesses:['S1 · archived actor']});
        render(body,view,de);
        if (!walk(body).some(e=>e.textContent==='S1 · archived actor')) throw new Error('Wrong L4 scope');
        render(body,{},de);
        if (body.children.length) throw new Error('Old analysis was evaluated');
        render(body,{...view,candidateReview:true},de);
        if (body.children.length) throw new Error('Candidate review');
    }
}
