import test,{before,after} from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import path from 'node:path';
import {chromium} from 'playwright';
import {createNavigationPollEvidence} from './ui-navigation-poll-evidence.mjs';
import {installBrowserApiFixture} from './canonical-browser-fixture.mjs';
const resources=process.env.TAXONOMY_TEST_RESOURCE_ROOT||path.resolve('taxonomy-app/src/main/resources');
let browser;
before(async()=>{browser=await chromium.launch({headless:true,...(process.env.CHROMIUM_EXECUTABLE?{executablePath:process.env.CHROMIUM_EXECUTABLE}:{}),args:['--no-sandbox','--disable-dev-shm-usage']});});
after(async()=>{await browser?.close();});

test('exact editor mutation preserves a real 412 when another writer advances the displayed model stand', async () => {
    const context = await browser.newContext();
    const page = await context.newPage();
    try {
        await page.route('http://editor.test/**', async route => {
            if (new URL(route.request().url()).pathname === '/api/architecture/editor/commands') {
                await new Promise(resolve => setTimeout(resolve, 40));
                return route.fulfill({status: 412, contentType: 'application/problem+json',
                    body: JSON.stringify({type:'about:blank',title:'Revision moved',status:412,code:'REVISION_MOVED'})});
            }
            return route.fulfill({contentType:'text/html',body:'<html><body>Editor fixture</body></html>'});
        });
        await page.goto('http://editor.test/');
        await page.evaluate(() => {
            window.__revisionStand = 'revision 7';
            window.TaxonomyI18n = {resolveUrl: value => value};
            window.TaxonomyAppChrome = {getContext: () => ({architecture: {repositoryId:'repo',
                workspaceScopeKey:'private-a',branch:'draft',modelStand:window.__revisionStand}})};
        });
        await page.addScriptTag({path:path.join(resources,'static/js/api/taxonomy-api-client.js')});
        await page.addScriptTag({path:path.join(resources,'static/js/api/architecture-editor-api.js')});
        const result = await page.evaluate(async () => {
            const scope = {repositoryId:'repo',workspaceScopeKey:'private-a',branch:'draft',revision:7};
            const pending = ArchitectureEditorApi.execute({context:scope,kind:'UPDATE_ELEMENT',
                id:'element-a',properties:{title:'Concurrent change'},
                metadata:{commandId:'command-a',correlationId:'command-a',causationId:'command-a',
                    rationale:'Reviewed update'}}).then(() => ({unexpectedSuccess:true}),
                    error => ({status:error.status,code:error.code,message:error.message}));
            window.__revisionStand = 'revision 8';
            return pending;
        });
        assert.equal(result.unexpectedSuccess,undefined);
        assert.equal(result.status,412,
            'A frozen exact-scope editor command must surface server revision conflicts, not ABORTED');
    } finally {
        await context.close();
    }
});



for(const canonicalization of ['stable','after-response','workspace-before-response'])test(`passive snapshot proof observes production scope and history changes (${canonicalization})`,async()=>{
    const context=await browser.newContext(),page=await context.newPage();
    const baseUrl='http://snapshot.test/',scope={repositoryId:'repository-1',workspaceId:'workspace-1',workspaceScopeKey:'workspace-1',branch:'draft'};
    const pins=new URLSearchParams(scope),sourcePins=new URLSearchParams({repositoryId:scope.repositoryId,workspaceId:scope.workspaceId,branch:scope.branch});
    const declaration={projectId:1,requirementId:2,requirementKey:'REQ-1',requirementText:'Frozen evidence',jobId:'job-1',jobStatus:'SUCCESS',itemStatus:'SUCCESS',snapshotId:'snapshot-1',repositoryId:scope.repositoryId,workspaceId:scope.workspaceId,branch:scope.branch,locale:'en'};
    const job={id:'job-1',projectId:1,workspaceId:'workspace-1',provider:'GEMINI',status:'SUCCESS',items:[{requirementId:2,requirementKey:'REQ-1',requirementVersionId:3,requirementVersionNumber:2,status:'SUCCESS',snapshotId:'snapshot-1',attempt:1}]};
    const data={projectId:1,requirementId:2,requirementKey:'REQ-1',snapshotId:'snapshot-1',snapshotStatus:'SUCCESS',workspaceId:'workspace-1',branchName:'draft',requirementText:'Frozen evidence',exportProvenance:{repositoryId:'repository-1',requirementVersionId:3}};
    const endpoint='/api/projects/1/analysis-jobs?'+pins,observer=createNavigationPollEvidence({browserName:'webkit',baseUrl});
    try{
        await observer.attach(page,context);
        // Inject only the native signature at a real lifecycle boundary. This
        // verifies passive proof collection, not WebKit engine reproduction.
        await context.exposeBinding('__fixtureDiscoveryCancellation',()=>observer.recordError({name:'Fetch API cannot load http',
            message:'/snapshot.test'+endpoint+' due to access control checks.',
            stack:'Fetch API cannot load '+baseUrl.slice(0,-1)+endpoint+' due to access control checks.\n'
                +'    at portfolioAwareFetch ('+baseUrl+'js/portfolio/taxonomy-portfolio-async.js:167:49)\n'
                +'    at getResponse ('+baseUrl+'js/api/portfolio-api.js:59:37)\n'
                +'    at getJson ('+baseUrl+'js/api/portfolio-api.js:68:49)\n'
                +'    at synchronizeCurrentProjectJobs ('+baseUrl+'js/portfolio/portfolio-analysis-job-synchronizer.js:77:52)'},17));
        await page.route(baseUrl+'**',route=>{
            const url=new URL(route.request().url());
            if(url.pathname.startsWith('/api/'))return route.fulfill({contentType:'application/json',body:JSON.stringify(
                url.pathname.includes('analysis-jobs')?job:url.pathname.includes('architecture-workbench')?data:{architectureMutationAllowed:true})});
            return route.fulfill({contentType:'text/html',body:url.pathname==='/projects'
                ?'<html lang="en"><style>.d-none{display:none}</style><section aria-labelledby="portfolioMetricsHeading"></section></html>'
                :'<html><section id="architectureSnapshotSource"><div id="requirementText"></div><div id="architectureCanvas"><span data-node-id="fixture">Node</span></div></section><span id="workflowState"></span></html>'});
        });
        await page.goto(baseUrl+'projects?projectId=1&'+sourcePins+'&lang=en');
        await page.evaluate(()=>{
            localStorage.setItem('taxonomy.portfolio.projectId','1');
            window.TaxonomyI18n={getBasePath:()=>'',resolveUrl:value=>value,getLocale:()=>'en'};
        });
        await installBrowserApiFixture(page,resources);
        await page.addScriptTag({path:path.join(resources,'static/js/shared/architecture-workflow.js')});
        await page.addScriptTag({path:path.join(resources,'static/js/api/portfolio-api.js')});
        await page.addScriptTag({path:path.join(resources,'static/js/portfolio/taxonomy-portfolio-async.js')});
        await page.evaluate(async pins=>{
            document.dispatchEvent(new Event('DOMContentLoaded'));
            const response=await fetch('/api/projects/1/analysis-jobs/job-1?'+pins);
            window.taxonomyPortfolioRegisterJob('/api/projects/1/analysis-jobs/job-1',await response.json());
        },sourcePins.toString());
        await page.locator('.job-toggle').click();
        assert.equal(await page.locator('#job-job-1').innerText(),'REQ-1 · Version 2 · Successful');
        assert.equal(await page.locator('.job-details > p').first().innerText(),'Job ID: job-1 · Project #1 · AI target: GEMINI');
        await page.evaluate(()=>window.addEventListener('beforeunload',()=>window.__fixtureDiscoveryCancellation()));
        await observer.begin('en','portfolio-snapshot',declaration);
        const destinationPins=new URLSearchParams(scope);
        if(canonicalization!=='stable')destinationPins.delete('workspaceScopeKey');
        const initialUrl=baseUrl+'?architectureSource=snapshot&projectId=1&snapshotId=snapshot-1&'+destinationPins+'&lang=en#architecture';
        await page.goto(initialUrl);
        await page.evaluate(()=>{window.TaxonomyI18n={resolveUrl:value=>value};});
        await installBrowserApiFixture(page,resources);
        await page.addScriptTag({path:path.join(resources,'static/js/shared/architecture-workspace.js')});
        await page.addScriptTag({path:path.join(resources,'static/js/api/architecture-workbench-api.js')});
        const navigation=await page.evaluate(async({scope,canonicalization})=>{
            const controller=window.TaxonomyArchitectureWorkspaceController,current=new URL(location.href);
            if(canonicalization==='workspace-before-response')history.replaceState(null,'',controller.urlFor(current,controller.parseSource(current)));
            const requestedAt={url:location.href,epoch:performance.timeOrigin};
            const data=await ArchitectureWorkbenchApi.load(1,'snapshot-1',controller.parseSource(new URL(location.href)));
            window.TaxonomyArchitectureWorkspace={isActive:()=>true,getSource:()=>({kind:'snapshot',...scope,projectId:'1',requirementId:2,requirementVersionId:3,snapshotId:'snapshot-1'}),getData:()=>data};
            document.getElementById('requirementText').textContent=data.requirementText;
            document.getElementById('workflowState').textContent='Saved analysis '+data.snapshotId;
            if(canonicalization!=='stable')history.replaceState(null,'',controller.urlFor(new URL(location.href),window.TaxonomyArchitectureWorkspace.getSource()));
            return{requestedAt,final:{url:location.href,epoch:performance.timeOrigin}};
        },{scope,canonicalization});
        assert.equal(navigation.requestedAt.epoch,navigation.final.epoch);
        if(canonicalization!=='stable')assert.notEqual(navigation.requestedAt.url,navigation.final.url);
        await observer.end('en',true,'portfolio-snapshot');await observer.verifyDestination('en','portfolio-snapshot');
        const proofs=observer.reconciliations();
        assert.equal(proofs.length,1,'The existing peer classifier must accept real original HTTP and canonical history evidence');
        assert.equal(proofs[0].sourceRender.job.heading,'REQ-1 · Version 2 · Successful');
        assert.equal(proofs[0].sourceRender.job.identity,'Job ID: job-1 · Project #1 · AI target: GEMINI');
        assert.equal(new URL(proofs[0].sourceRequest.url).searchParams.get('workspaceScopeKey'),scope.workspaceId,'The production scopedFetch adds the fourth source pin');
        assert.equal(sourcePins.has('workspaceScopeKey'),false,'The caller supplied only the three original scope pins');
        assert.equal(proofs[0].request.pageUrl,navigation.requestedAt.url);
        assert.equal(proofs[0].newDocument.url,navigation.final.url);
        assert.equal(proofs[0].lifecycle.documentStart.url,initialUrl);
    }finally{await context.close();}
});

async function fixture(standaloneUrl=null){
    const page=await browser.newPage();
    if(standaloneUrl){
        await page.route('http://editor.test/**',route=>route.fulfill({body:'',contentType:'text/html'}));
        await page.goto(standaloneUrl);
    }
    const html=await readFile(path.join(resources,'templates/architecture-editor.html'),'utf8');
    const body=await page.evaluate(template=>{
        const parsed=new DOMParser().parseFromString(template,'text/html');
        parsed.querySelectorAll('script,link').forEach(node=>node.remove());
        return parsed.body.innerHTML;
    },html);
    await page.setContent(`${standaloneUrl?'':'<div id="architectureWorkspace"></div>'}<section id="architectureWorkingSource">${body}</section>`);
    await page.evaluate(()=>{
        window.loaded=[];window.published=[];window.navigation=[];window.focusCalls=[];window.unfocusCalls=0;window.diagramActivity=[];window.rendered=[];
        window.TaxonomyI18n={ready:()=>Promise.resolve(),t:key=>key};
        window.ArchitectureEditorRenderer=(_element,_select,_relation,_summary,_region,_suggestion,onChange)=>{
            let state={selectedNodeId:null,mode:'overview'};
            const changed=()=>onChange?.({...state});
            return {render(...args){rendered.push(args);state.selectedNodeId=args[1]||null;changed();},
                select(id){state.selectedNodeId=id;changed();},presentFocus(){},fit(){},
                focus(...args){focusCalls.push(args.map(value=>typeof value));if(state.selectedNodeId){state.mode='focus';changed();}},
                unfocus(){unfocusCalls++;state.mode='overview';changed();},zoom(){},setActive(value){diagramActivity.push(value);}};
        };
        window.TaxonomyPlanningEditor={create:()=>({render(){},setEnabled(){}})};
        window.ArchitectureFocusPanel=options=>{
            window.editorFocusFixture={options,receipts:[],undos:[]};
            return {observe(){},review(){},setLocked(){},setContext(){},select(){},
                accepted:(id,receipt)=>editorFocusFixture.receipts.push({id,receipt}),
                undone:id=>editorFocusFixture.undos.push(id)};
        };
        window.AnalysisSnapshotAdoption=()=>({setLocked(){},update(){},getSource:()=>null});
        window.TaxonomyAppChrome={updateContext:value=>published.push(value)};
        window.ArchitectureEditorApi={load:async(scope,revision,_signal,layout,layoutRevision,viewId)=>{
            loaded.push({scope,revision,layout,layoutRevision,viewId});
            return {document:{context:{repositoryId:scope.repositoryId||'repo',workspaceScopeKey:scope.workspaceScopeKey||'private-a',branch:scope.branch||'draft/a',actor:'alice',revision:revision||'7',commit:null},source:'WORKSPACE_REVISION',projectionState:'READY',dsl:'',history:[],versions:[]},
                mayEdit:true,model:{elements:[],relations:[],evidence:[],packages:[],views:[]},scene:{nodes:[],edges:[]},searchIndex:[],history:[],versions:[],
                schema:{elementTypes:['capability'],relationTypes:[],relationStatuses:['proposed'],layoutStrategy:layout||'stable',layoutRevision:layoutRevision??0}};
        }};
        history.replaceState=(_state,_title,url)=>navigation.push({kind:'replace',url:String(url)});history.pushState=(_state,_title,url)=>navigation.push({kind:'push',url:String(url)});
    });
    await page.addScriptTag({path:path.join(resources,'static/js/architecture-brief.js')});
    await page.addScriptTag({path:path.join(resources,'static/js/architecture-responsibility-tree.js')});
    await page.addScriptTag({path:path.join(resources,'static/js/architecture-editor.js')});
    return page;
}

test('the editor shows bilingual catalogue text separately from editable architecture text', async () => {
    const page = await fixture();
    try {
        await page.evaluate(async () => {
            const load = ArchitectureEditorApi.load;
            ArchitectureEditorApi.exportUrl = () => '/export';
            ArchitectureEditorApi.load = async (...args) => {
                const view = await load(...args);
                view.model.elements = [
                    {id:'BP-1016', type:'Process', title:'Accounting',
                        description:'Project-specific observation', extensions:{}},
                    {id:'local-process', type:'Process', title:'Local process', extensions:{}}
                ];
                view.scene.nodes = view.model.elements.map(item => ({id:item.id, label:item.title}));
                view.schema.elementTypes = ['Process'];
                view.displayTitles = {'BP-1016':'Rechnungswesen'};
                view.catalogueTexts = {'BP-1016':{title:'Rechnungswesen', originalTitle:'Accounting',
                    description:'Militärische Organisationen halten Rechnungslegungsvorgaben ein.',
                    descriptionLanguage:'de'}};
                return view;
            };
            const editor = TaxonomyArchitectureEditor.mount(document.getElementById('architectureWorkingSource'));
            await editor.activate({kind:'working', repositoryId:'repo', workspaceScopeKey:'private-a', branch:'draft/a'});
        });
        await page.locator('#editorTree [data-select-id="BP-1016"]').click();
        const entry = page.locator('#editorCatalogue');
        const summary = entry.locator('summary');
        assert.match(await summary.textContent(), /Rechnungswesen\s*\(Accounting\)/);
        assert.equal(await entry.locator('#editorCatalogueOriginal').getAttribute('lang'), 'en');
        await summary.focus();
        await page.keyboard.press('Enter');
        assert.match(await entry.locator('#editorCatalogueDescription').innerText(), /^Militärische/);
        assert.equal(await page.locator('#editorTitle').inputValue(), 'Accounting');
        assert.equal(await page.locator('#editorDescription').inputValue(), 'Project-specific observation');
        await page.locator('#editorTree [data-select-id="local-process"]').click();
        assert.equal(await entry.isVisible(), false);
    } finally {
        await page.close();
    }
});

for (const workspaceId of ['private-a', '__shared__'])
test(`working tree updates a responsibility through preview, accept and reload in ${workspaceId}`, async () => {
    const page = await fixture();
    try {
        await page.evaluate(async workspaceId => {
            const original = ArchitectureEditorApi.load;
            const property = 'x-responsible-organization-id';
            let override = '', revision = 7, sequence = 0;
            window.responsibilityPreviews = [];
            window.responsibilityAccepted = [];
            window.responsibilityReadPins = [];
            window.responsibilityWritePins = [];
            crypto.randomUUID = () => '00000000-0000-4000-8000-' + String(++sequence).padStart(12, '0');
            TaxonomyI18n.t = (key, ...args) => [key, ...args].join(' ');
            ArchitectureEditorApi.exportUrl = () => '/export';
            ArchitectureEditorApi.load = async (...args) => {
                const view = await original(...args);
                responsibilityReadPins.push(args[0].workspaceId ?? (args[0].workspaceScopeKey === '__shared__' ? '' : args[0].workspaceScopeKey));
                view.document.context.revision = revision;
                view.document.context.writeMode = 'PRIVATE_WORKSPACE';
                view.schema.elementTypes = ['BusinessRole'];
                view.model.organizations = [
                    {id:'org-hq', title:'Headquarters', parentId:null},
                    {id:'org-medical', title:'Medical service', parentId:'org-hq'}
                ];
                view.model.elements = [
                    {id:'BR-1002', type:'BusinessRole', title:'Advisors and Liaison Roles', extensions:{[property]:'org-hq'}},
                    {id:'BR-1081', type:'BusinessRole', title:'Medical Advisor Roles', extensions:override ? {[property]:override} : {}}
                ];
                view.hierarchy = {
                    'BR-1002':{parentId:null, organizationId:'org-hq', sourceElementId:'BR-1002', legacyOrganization:null},
                    'BR-1081':{parentId:'BR-1002', organizationId:override || 'org-hq',
                        sourceElementId:override ? 'BR-1081' : 'BR-1002', legacyOrganization:null}
                };
                view.scene.nodes = view.model.elements.map(item => ({id:item.id, label:item.title}));
                view.searchIndex = view.model.elements.map(item => ({id:item.id, text:item.title.toLowerCase()}));
                return view;
            };
            ArchitectureEditorApi.preview = async command => {
                responsibilityPreviews.push(structuredClone(command));
                return {context:command.context, change:{changes:[{id:command.id, before:override, after:command.properties[property]}]}};
            };
            ArchitectureEditorApi.execute = async command => {
                responsibilityWritePins.push(command.context.workspaceId ?? command.context.workspaceScopeKey);
                responsibilityAccepted.push(JSON.parse(JSON.stringify(command)));
                override = command.properties[property];
                return {context:{...command.context, revision:++revision}, projectionState:'READY'};
            };
            window.editor = TaxonomyArchitectureEditor.mount(document.getElementById('architectureWorkingSource'));
            await editor.activate({kind:'working', repositoryId:'repo', workspaceId, workspaceScopeKey:workspaceId, branch:'draft/a'});
        }, workspaceId);

        const parent = page.locator('#editorTree [data-toggle-id="BR-1002"]');
        assert.equal(await parent.isVisible(), true);
        await parent.click();
        await page.locator('#editorTree [data-select-id="BR-1081"]').click();
        assert.equal(await page.locator('#editorSelection').innerText(), 'BR-1081');
        assert.equal(await page.locator('#editorOrganization').inputValue(), '');
        const inherited = await page.locator('#editorResponsibilitySource').innerText();
        assert.match(inherited, /Headquarters/);
        assert.match(inherited, /BR-1002|Advisors and Liaison Roles/);
        assert.equal(await page.locator('#editorOrganization option[value="org-medical"]').count(), 1);

        for (const [index, value] of ['org-medical', ''].entries()) {
            await page.locator('#editorOrganization').selectOption(value);
            await page.locator('#editorRationale').fill(value ? 'Assign medical service' : 'Use responsibility inherited from the parent');
            await page.locator('#editorPreviewElement').click();
            await page.locator('#editorPreviewDialog[open]').waitFor();
            const preview = await page.evaluate(() => responsibilityPreviews.at(-1));
            assert.equal(preview.kind, 'UPDATE_ELEMENT');
            assert.equal(preview.id, 'BR-1081');
            assert.deepEqual(preview.properties, {'x-responsible-organization-id':value});
            assert.equal(await page.evaluate(() => responsibilityAccepted.length), index);
            await page.locator('#editorAccept').click();
            await page.waitForFunction(count => responsibilityAccepted.length === count &&
                !document.querySelector('#editorPreviewDialog').open && !document.querySelector('#editorPreviewElement').disabled, index + 1);
            assert.deepEqual(await page.evaluate(() => responsibilityAccepted.at(-1)), preview);
            assert.equal(await page.locator('#editorOrganization').inputValue(), value);
            assert.equal(await page.evaluate(() => responsibilityWritePins.at(-1)), workspaceId);
            assert.equal(await page.evaluate(() => responsibilityReadPins.at(-1)), workspaceId);
            assert.equal(await page.evaluate(() => Object.hasOwn(responsibilityAccepted.at(-1).context, 'workspaceId')), false);
        }
        assert.equal(await page.locator('#editorResponsibilitySource').innerText(), inherited);
        assert.equal(await page.locator('#editorTree [data-select-id="BR-1081"]').getAttribute('aria-current'), 'true');
    } finally {
        await page.close();
    }
});

test('working proposal and inverse execute only after a visible exact preview', async () => {
    const page = await fixture();
    try {
        await page.evaluate(async () => {
            const baseLoad = ArchitectureEditorApi.load;
            let revision = 7, rejected = false, sequence = 0;
            const previews = [], commands = [];
            window.editorFocusFixtureLog = { previews, commands };
            crypto.randomUUID = () => '00000000-0000-4000-8000-' + String(++sequence).padStart(12, '0');
            ArchitectureEditorApi.exportUrl = () => '/export';
            ArchitectureEditorApi.load = async (...args) => {
                const view = await baseLoad(...args);
                Object.assign(view.document.context, { revision, writeMode:'PRIVATE_WORKSPACE' });
                return view;
            };
            ArchitectureEditorApi.preview = async command => {
                previews.push(JSON.parse(JSON.stringify(command)));
                if (rejected) throw Object.assign(new Error('Proposal evidence belongs to the previous revision'), {status:412});
                return {context:command.context,change:{changes:[{id:'source SUPPORTS target',
                    before:command.kind === 'UNDO' ? 'source SUPPORTS target' : null,
                    after:command.kind === 'UNDO' ? null : 'source SUPPORTS target'}]}};
            };
            ArchitectureEditorApi.execute = async command => {
                commands.push(JSON.parse(JSON.stringify(command)));
                if (commands.length === 1) {
                    revision++;
                    throw Object.assign(new Error('Response lost after commit'), {status:0});
                }
                if (command.kind === 'UNDO') revision++;
                return {context:{...command.context,revision},operationId:command.metadata.commandId,projectionState:'READY'};
            };
            window.moveProposalRevision = () => { rejected = true; revision++; };
            window.editor = TaxonomyArchitectureEditor.mount(document.getElementById('architectureWorkingSource'));
            await editor.activate({kind:'working',repositoryId:'repo',workspaceScopeKey:'private-a',branch:'draft/a'});
            window.workingCandidate = {id:'candidate',sourceId:'source',targetId:'target',relationType:'SUPPORTS',
                properties:{provenance:'architecture-focus','x-focus-evidence':'exact proof'},context:editor.getData().document.context};
        });

        await page.locator('#editorTitle').fill('Unrelated unsaved edit');
        await page.evaluate(() => editorFocusFixture.options.accept(workingCandidate));
        const dialog = page.locator('#editorPreviewDialog');
        assert.equal(await dialog.isVisible(), true);
        assert.equal(await page.evaluate(() => editorFocusFixtureLog.commands.length), 0);
        assert.match(await page.locator('#editorChanges').innerText(), /source — SUPPORTS → target/);
        assert.equal(await page.locator('#editorChanges details').getAttribute('open'), null);
        assert.equal(await page.locator('#editorAccept').innerText(), 'relationshipReview.acceptRelation');
        await page.locator('#editorCancel').click();
        assert.equal(await page.evaluate(() => editorFocusFixtureLog.commands.length), 0);

        await page.evaluate(() => editorFocusFixture.options.accept(workingCandidate));
        await page.locator('#editorAccept').click();
        await page.getByText('Response lost after commit').waitFor();
        assert.equal(await dialog.isVisible(), true);
        assert.equal(await page.evaluate(() => editorFocusFixture.receipts.length), 0);
        await page.locator('#editorAccept').click();
        await page.waitForFunction(() => !document.querySelector('#editorPreviewDialog').open
            && editor.getData().document.context.revision === 8);
        const accepted = await page.evaluate(() => ({
            receipt:editorFocusFixture.receipts[0], attempts:editorFocusFixtureLog.commands, preview:editorFocusFixtureLog.previews.at(-1)
        }));
        assert.equal(accepted.receipt.id, 'candidate');
        assert.deepEqual(accepted.attempts, [accepted.preview, accepted.preview]);
        assert.equal(accepted.preview.properties['x-focus-evidence'], 'exact proof');
        assert.equal(await page.locator('#editorTitle').inputValue(), 'Unrelated unsaved edit');

        await page.evaluate(() => editorFocusFixture.options.undo({...workingCandidate,accepted:editorFocusFixture.receipts[0].receipt}));
        assert.equal(await dialog.isVisible(), true);
        assert.equal(await page.evaluate(() => editorFocusFixtureLog.commands.length), 2);
        const undo = await page.evaluate(() => editorFocusFixtureLog.previews.at(-1));
        assert.equal(undo.kind, 'UNDO');
        assert.equal(undo.targetOperationId, accepted.receipt.receipt.operationId);
        await page.locator('#editorAccept').click();
        await page.waitForFunction(() => editor.getData().document.context.revision === 9);
        assert.deepEqual(await page.evaluate(() => editorFocusFixture.undos), ['candidate']);

        await page.evaluate(() => {
            moveProposalRevision();
            return editorFocusFixture.options.accept({...workingCandidate,id:'stale-candidate',context:editor.getData().document.context});
        });
        assert.equal(await dialog.isVisible(), true);
        assert.equal(await page.locator('#editorAccept').isDisabled(), true);
        assert.equal(await page.locator('#editorReapply').isVisible(), false);
        assert.match(await page.locator('#editorPreviewError').innerText(), /previous revision/);
        assert.equal(await page.evaluate(() => editorFocusFixtureLog.commands.length), 3);
    } finally {
        await page.close();
    }
});

test('selected working proposals share a single preview and a single write', async () => {
    const page = await fixture();
    try {
        await page.evaluate(async () => {
            const baseLoad = ArchitectureEditorApi.load;
            window.batchRequests = [];
            crypto.randomUUID = () => '00000000-0000-4000-8000-000000000001';
            ArchitectureEditorApi.exportUrl = () => '/export';
            ArchitectureEditorApi.load = async (...args) => {
                const view = await baseLoad(...args);
                view.model.elements = ['Source application','First service','Second service'].map((title, index) => ({id:`e${index}`,title}));
                return view;
            };
            ArchitectureEditorApi.preview = async command => {
                batchRequests.push({preview:command});
                return {context:command.context,change:{changes:command.relations.map(relation => ({
                    id:`relation:${relation.sourceId} ${relation.relationType} ${relation.targetId}`,before:null,after:'DSL block'
                }))}};
            };
            ArchitectureEditorApi.execute = async command => {
                batchRequests.push({write:command});
                return {context:{...command.context,revision:Number(command.context.revision)+1},operationId:command.metadata.commandId,projectionState:'READY'};
            };
            const editor = TaxonomyArchitectureEditor.mount(document.getElementById('architectureWorkingSource'));
            await editor.activate({kind:'working',repositoryId:'repo',workspaceScopeKey:'private-a',branch:'draft/a'});
            const context = editor.getData().document.context;
            await editorFocusFixture.options.acceptSelection(['e1','e2'].map((targetId, index) => ({id:`candidate-${index}`,sourceId:'e0',
                targetId,relationType:'SUPPORTS',context,rationale:`Evidence ${index}`,properties:{'x-focus-evidence':`Quote ${index}`}})));
        });
        assert.equal(await page.locator('#editorPreviewDialog').isVisible(),true);
        assert.match(await page.locator('#editorChanges').innerText(), /Source application .* First service/);
        assert.match(await page.locator('#editorChanges').innerText(), /Source application .* Second service/);
        assert.equal(await page.evaluate(() => batchRequests.length),1);
        await page.locator('#editorAccept').click();
        await page.waitForFunction(() => !document.querySelector('#editorPreviewDialog').open && editorFocusFixture.receipts.length === 2);
        const requests = await page.evaluate(() => batchRequests);
        assert.equal(requests.length,2);
        assert.deepEqual(requests[0].preview,requests[1].write);
        assert.equal(requests[1].write.kind,'CREATE_RELATIONS');
        assert.deepEqual(requests[1].write.relations.map(relation => [relation.targetId,relation.properties['x-focus-evidence']]),
            [['e1','Quote 0'],['e2','Quote 1']]);
    } finally {
        await page.close();
    }
});

test('the working editor supplies its authoritative taxonomy type mapping to the shared renderer',async()=>{
    const page=await fixture();try{
        const actual=await page.evaluate(async()=>{
            const load=ArchitectureEditorApi.load;
            ArchitectureEditorApi.load=async(...args)=>{const result=await load(...args);result.schema.typeRoots={Capability:'CP',System:'SY'};return result;};
            window.editor=TaxonomyArchitectureEditor.mount(document.getElementById('architectureWorkingSource'));
            await editor.activate({kind:'working',repositoryId:'repo',workspaceScopeKey:'private-a',branch:'draft/a'});
            return rendered.at(-1)[2];
        });
        assert.deepEqual(actual,{Capability:'CP',System:'SY'});
    }finally{await page.close();}
});
for(const workspace of ['private-a','', '__shared__'])test(`standalone editor keeps source pins and rejects URL object keys (${workspace||'shared'})`,async()=>{
    const pins={repositoryId:'repo',workspaceId:workspace,workspaceScopeKey:workspace||'__shared__',branch:'draft/a',
        projectId:'42',requirementId:'7',requirementVersionId:'9',snapshotId:'snapshot-A',revision:'17',
        viewId:'view-A',layout:'stable',layoutRevision:'3',sourceRepositoryId:'source-repo',
        sourceWorkspaceId:workspace?'':'source-private',sourceWorkspaceScopeKey:workspace?'__shared__':'source-private',sourceBranch:'frozen/source',
        sourceProjectId:'52',sourceRequirementId:'8',sourceRequirementVersionId:'11',sourceSnapshotId:'source-A',adoption:'preview'};
    const query=new URLSearchParams(pins);
    for(const key of ['__proto__','constructor','prototype','hasOwnProperty','mayEdit','unexpected'])query.set(key,'untrusted');
    query.set('kind','snapshot');query.set('lang','de');
    const page=await fixture('http://editor.test/taxonomy/architecture/editor?'+query);
    try{
        await page.waitForFunction(()=>document.body.__architectureEditor?.getData());
        const actual=await page.evaluate(()=>document.body.__architectureEditor.getSource());
        for(const [key,value]of Object.entries(pins))assert.equal(actual[key],value,key);
        assert.equal(actual.kind,'working');
        for(const key of ['__proto__','constructor','prototype','hasOwnProperty','mayEdit','unexpected'])
            assert.equal(Object.hasOwn(actual,key),false,'Untrusted URL property escaped into source: '+key);
        assert.deepEqual(await page.evaluate(()=>loaded[0]),{scope:{repositoryId:'repo',workspaceId:workspace,workspaceScopeKey:workspace||'__shared__',branch:'draft/a'},revision:'17',layout:'stable',layoutRevision:'3',viewId:'view-A'});
        assert.equal(new URL(page.url()).searchParams.get('lang'),'de');
        await page.evaluate(()=>window.dispatchEvent(new PopStateEvent('popstate')));
        assert.equal(await page.evaluate(()=>Object.hasOwn(document.body.__architectureEditor.getSource(),'constructor')),false,'History replay must keep the same safe source boundary');
    }finally{await page.close();}
});
test('workspace-only editor deep link retains the private pin after the backend resolves repository and branch', async () => {
    const page = await fixture('http://editor.test/taxonomy/architecture/editor?workspaceId=__shared__&lang=de');
    try {
        await page.waitForFunction(() => document.body.__architectureEditor?.getData());
        const source = await page.evaluate(() => document.body.__architectureEditor.getSource());
        assert.equal(source.repositoryId, 'repo');
        assert.equal(source.branch, 'draft/a');
        assert.equal(source.workspaceId, '__shared__');
        const restored = await page.evaluate(() => navigation.at(-1).url);
        assert.equal(new URL(restored).searchParams.get('workspaceId'), '__shared__');
    } finally { await page.close(); }
});
test('legacy central editor selection does not reuse the private workspace behind the shared display key', async () => {
    const page = await fixture('http://editor.test/taxonomy/architecture/editor?workspaceId=__shared__&lang=de');
    try {
        await page.waitForFunction(() => document.body.__architectureEditor?.getData());
        const current = await page.evaluate(async () => {
            const editor = document.body.__architectureEditor;
            const {workspaceId, ...legacyCentral} = editor.getSource();
            await editor.activate(legacyCentral);
            return {reads:loaded.length, workspaceId:editor.getSource().workspaceId};
        });
        assert.deepEqual(current, {reads:2, workspaceId:''});
    } finally { await page.close(); }
});
test('embedded editor loads only when activated and retains an unaccepted form across suspension',async()=>{
    const page=await fixture();try{
        assert.equal(await page.evaluate(()=>loaded.length),0,'Hidden editor must not load or replace the analysis context');
        assert.equal(await page.evaluate(async()=>{window.editor=TaxonomyArchitectureEditor.mount(document.getElementById('architectureWorkingSource'));return editor.activate({kind:'working',repositoryId:'repo',workspaceScopeKey:'private-a',branch:'draft/a'});}),true,await page.locator('#editorError').textContent());
        assert.equal(await page.evaluate(()=>loaded.length),1);
        await page.locator('#editorTitle').fill('Unaccepted design draft');
        await page.evaluate(()=>editor.suspend());
        await page.evaluate(async()=>{await editor.activate(editor.getSource());});
        assert.equal(await page.locator('#editorTitle').inputValue(),'Unaccepted design draft');
        assert.equal(await page.evaluate(()=>loaded.length),1,'Same-source return must retain the mounted form');
    }finally{await page.close();}
});
for (const navigate of [false, true]) test('brief acceptance preserves an unrelated draft or in-flight selection: ' + navigate, async () => {
    const page = await fixture();
    try {
        await page.evaluate(async () => {
            if (!crypto.randomUUID) Object.defineProperty(crypto,'randomUUID',{value:()=> '360b7033-b798-47a4-8442-8077a479d556'});
            const original = ArchitectureEditorApi.load;
            ArchitectureEditorApi.load = async (...args) => {
                const result = await original(...args);
                result.document.context.revision = loaded.length;
                result.architectureBrief = {present:true, version:'1', fields:{objective:'Registry',targetOrganizationId:'office'}, references:[], bindings:[]};
                result.model.organizations = [{id:'office',title:'Office',extensions:{'x-preferred-fragment.registry':'saved-fragment'}}];
                result.model.elements = [{id:'saved-fragment',type:'capability',title:'Saved fragment'},
                    {id:'draft-fragment',type:'capability',title:'Draft fragment'}];
                result.schema.fragmentFamilies = ['registry'];
                if (args[0].workspaceScopeKey === 'private-b') await new Promise(resolve => window.finishNavigation = resolve);
                return result;
            };
            window.preferencePreviews = [];
            window.pinAcceptances = [];
            ArchitectureEditorApi.exportUrl = () => '/export';
            ArchitectureEditorApi.preview = async command => {
                preferencePreviews.push(command);
                return {context:command.context,change:{changes:[{id:'organization:office',before:'saved',after:'proposed'}]}};
            };
            window.TaxonomyArchitectureLifecycleApi = {
                overview: async context => ({context, mayEdit:true, requirements:[]}),
                previewBriefScope: async () => ({fingerprint:'digest', bindings:[]}),
                acceptBriefScope: request => {
                    pinAcceptances.push(request);
                    return new Promise(resolve => window.finishAcceptance = () => resolve({state:'CHECKPOINTED',context:request.context}));
                }
            };
            window.editor = TaxonomyArchitectureEditor.mount(document.getElementById('architectureWorkingSource'));
            await editor.activate({kind:'working',repositoryId:'repo',workspaceScopeKey:'private-a',branch:'draft/a'});
        });
        await page.locator('#editorTitle').fill('Unrelated unsaved element');
        await page.locator('#editorBriefFields-objective').fill('Unsaved objective');
        await page.locator('#editorBriefReason').fill('Reason for objective');
        await page.locator('#editorBriefReferenceFields-identifier').fill('Unsubmitted reference');
        await page.locator('#editorBriefReferenceReason').fill('Reason for reference');
        await page.locator('#editorBriefPreferenceForm').evaluate(form => { form.closest('details').open = true; });
        await page.locator('#editorBriefElement').selectOption('draft-fragment');
        await page.locator('#editorBriefPreferenceReason').fill('Reason for local preference');
        await page.locator('#editorBriefPinEdit').click();
        await page.locator('#editorBriefPinReason').fill('Review scope');
        await page.locator('#editorBriefPinForm button').click();
        await page.locator('#editorBriefPinAccept').click();
        if (navigate) {
            await page.evaluate(() => { window.newSelection = editor.activate({kind:'working',repositoryId:'repo',
                workspaceScopeKey:'private-b',branch:'draft/b'}); });
            await page.waitForFunction(() => typeof finishNavigation === 'function');
        }
        await page.evaluate(() => window.finishAcceptance());
        if (navigate) {
            await page.evaluate(() => { window.finishNavigation(); return window.newSelection; });
            assert.equal(await page.evaluate(()=>editor.getData().document.context.workspaceScopeKey), 'private-b');
            assert.deepEqual(await page.evaluate(()=>loaded.map(r=>r.scope.workspaceScopeKey)), ['private-a','private-b']);
            assert.equal(await page.locator('#editorBriefElement').inputValue(), 'saved-fragment');
            assert.equal(await page.locator('#editorBriefPreferenceReason').inputValue(), '');
        } else {
            await page.waitForFunction(()=>loaded.length === 2 && document.querySelector('#architectureEditor').getAttribute('aria-busy') === 'false');
            assert.equal(await page.locator('#editorTitle').inputValue(),'Unrelated unsaved element');
            assert.equal(await page.locator('#editorBriefFields-objective').inputValue(),'Unsaved objective');
            assert.equal(await page.locator('#editorBriefReferenceFields-identifier').inputValue(),'Unsubmitted reference');
            assert.equal(await page.locator('#editorBriefReason').inputValue(),'Reason for objective');
            assert.equal(await page.locator('#editorBriefReferenceReason').inputValue(),'Reason for reference');
            assert.equal(await page.locator('#editorBriefElement').inputValue(),'draft-fragment');
            assert.equal(await page.locator('#editorBriefPreferenceReason').inputValue(),'Reason for local preference');
        }
        assert.equal(await page.locator('#editorBriefPinAccept').isHidden(), true);
        await page.locator('#editorBriefPinAccept').evaluate(button => button.click());
        assert.equal(await page.evaluate(() => pinAcceptances.length), 1, 'The previous revision\'s acceptance token is invalidated');
        if (!navigate) {
            await page.locator('#editorBriefPreferenceForm button').click();
            await page.waitForFunction(() => preferencePreviews.length === 1);
            const preview = await page.evaluate(() => preferencePreviews[0]);
            assert.equal(preview.context.revision, 2, 'The retained preference needs a fresh review at the new revision');
            assert.equal(preview.kind, 'SET_FRAGMENT_PREFERENCE');
            assert.equal(preview.id, 'office');
            assert.deepEqual(preview.properties, {fragmentId:'registry',elementId:'draft-fragment'});
            assert.equal(preview.metadata.rationale, 'Reason for local preference');
        }
    } finally { await page.close(); }
});
test('unsaved architecture objective participates in working-editor navigation protection', async () => {
    const page = await fixture();
    try {
        const opened = await page.evaluate(async () => {
            window.editor = TaxonomyArchitectureEditor.mount(document.getElementById('architectureWorkingSource'));
            return editor.activate({kind:'working', repositoryId:'repo', workspaceScopeKey:'private-a', branch:'draft/a'});
        });
        assert.equal(opened, true);
        await page.locator('#editorBriefFields-objective').fill('Decision still being drafted');
        page.once('dialog', dialog => dialog.dismiss());
        assert.equal(await page.evaluate(() => editor.hasDraft()), true);
        const mayLeave = await page.evaluate(() => editor.canLeave({kind:'working', repositoryId:'repo',
            workspaceScopeKey:'private-b', branch:'draft/b'}, {retain:false}));
        assert.equal(mayLeave, false);
        assert.equal(await page.locator('#editorBriefFields-objective').inputValue(), 'Decision still being drafted');
    } finally {
        await page.close();
    }
});
test('a dirty editor refuses changing the exact source when discard is declined',async()=>{
    const page=await fixture();try{
        assert.equal(await page.evaluate(async()=>{window.editor=TaxonomyArchitectureEditor.mount(document.getElementById('architectureWorkingSource'));return editor.activate({kind:'working',repositoryId:'repo',workspaceScopeKey:'private-a',branch:'draft/a'});}),true,await page.locator('#editorError').textContent());
        await page.locator('#editorTitle').fill('Keep my draft');
        await page.evaluate(()=>window.confirm=()=>false);
        assert.equal(await page.evaluate(()=>editor.canLeave({kind:'working',repositoryId:'repo',workspaceScopeKey:'private-b',branch:'draft/b'},{retain:false})),false);
        assert.equal(await page.locator('#editorTitle').inputValue(),'Keep my draft');
    }finally{await page.close();}
});

test('quick undo previews the latest personal operation and protects an unaccepted draft',async()=>{
    const page=await fixture();try{
        await page.evaluate(async()=>{
            const original=ArchitectureEditorApi.load;
            crypto.randomUUID=()=> '123e4567-e89b-42d3-a456-426614174000';
            window.quickPreviews=[];window.quickCommands=[];
            ArchitectureEditorApi.load=async(...args)=>{
                const view=await original(...args);
                view.document.history=[{operationId:'operation-7',kind:'CREATE_ELEMENT',actor:'alice',revision:7,occurredAt:'now',rationale:'Create capability'}];
                view.document.historyTargets={undo:view.document.history[0],redo:null};
                return view;
            };
            ArchitectureEditorApi.preview=async command=>{
                quickPreviews.push(command);
                return {context:command.context,change:{changes:[{id:'one',before:'before',after:'after'}]}};
            };
            ArchitectureEditorApi.execute=async command=>{quickCommands.push(command);};
            window.editor=TaxonomyArchitectureEditor.mount(document.getElementById('architectureWorkingSource'));
            await editor.activate({kind:'working',repositoryId:'repo',workspaceScopeKey:'private-a',branch:'draft/a'});
            window.confirm=()=>false;
        });
        assert.equal(await page.locator('#editorQuickUndo').isEnabled(),true);
        assert.equal(await page.locator('#editorQuickRedo').isDisabled(),true);
        await page.locator('#editorTitle').fill('Unaccepted draft');
        await page.locator('#editorQuickUndo').click();
        assert.equal(await page.evaluate(()=>quickPreviews.length),0);
        assert.equal(await page.locator('#editorTitle').inputValue(),'Unaccepted draft');
        await page.evaluate(()=>window.confirm=()=>true);
        await page.locator('#editorQuickUndo').click();
        await page.locator('#editorPreviewDialog[open]').waitFor();
        const previews=await page.evaluate(()=>quickPreviews);
        assert.equal(previews.length,1);
        assert.equal(previews[0].kind,'UNDO');
        assert.equal(previews[0].targetOperationId,'operation-7');
        assert.ok(previews[0].metadata.rationale);
        assert.equal(await page.evaluate(()=>quickCommands.length),0,'Preview must not change the architecture');
        await page.locator('#editorCancel').click();
        assert.equal(await page.locator('#editorTitle').inputValue(),'Unaccepted draft');
    }finally{await page.close();}
});

for(const removed of [false,true])test(`quick undo conflict and canceled re-preview retain a package draft (${removed?'deleted':'retained'} package)`,async()=>{
    const page=await fixture();try{
        await page.evaluate(async removed=>{
            const original=ArchitectureEditorApi.load;
            crypto.randomUUID=()=> '123e4567-e89b-42d3-a456-426614174000';
            window.packageReads=0;window.packagePreviews=[];window.packageCommands=[];
            ArchitectureEditorApi.load=async(...args)=>{
                const view=await original(...args);
                view.document.context.revision=++packageReads===1?7:8;
                view.document.history=[{operationId:'operation-7',kind:'CREATE_ELEMENT',actor:'alice',revision:7,occurredAt:'now',rationale:'Create capability'}];
                view.document.historyTargets={undo:view.document.history[0],redo:null};
                view.model.packages=packageReads===1 || !removed?[
                    {id:'package-a',title:'Original package',description:'Original description',parentId:'parent-a',position:1},
                    {id:'parent-a',title:'Original parent',description:'',parentId:null,position:0}
                ]:[];
                return view;
            };
            ArchitectureEditorApi.preview=async command=>{
                packagePreviews.push(command);
                if(packagePreviews.length===1)throw Object.assign(new Error('Revision changed'),{status:412});
                return {context:command.context,change:{changes:[{id:'one',before:'before',after:'after'}]}};
            };
            ArchitectureEditorApi.execute=async command=>{packageCommands.push(command);};
            window.editor=TaxonomyArchitectureEditor.mount(document.getElementById('architectureWorkingSource'));
            await editor.activate({kind:'working',repositoryId:'repo',workspaceScopeKey:'private-a',branch:'draft/a'});
            window.confirm=()=>true;
        },removed);
        await page.locator('#editorPackage').selectOption('package-a');
        await page.locator('#editorPackageTitle').fill('Unaccepted package name');
        await page.locator('#editorPackageDescription').fill('Unaccepted package description');
        await page.locator('#editorPackageParent').selectOption('parent-a');
        await page.locator('#editorPackagePosition').fill('4');
        await page.locator('#editorQuickUndo').click();
        await page.locator('#editorReapply:visible').waitFor();
        await page.locator('#editorReapply').click();
        await page.waitForFunction(()=>packagePreviews.length===2 && !document.getElementById('editorAccept').disabled);
        await page.locator('#editorCancel').click();
        assert.deepEqual(await page.evaluate(()=>Object.fromEntries(['editorPackage','editorPackageTitle','editorPackageDescription','editorPackageParent','editorPackagePosition']
            .map(id=>[id,document.getElementById(id).value]))),{
            editorPackage:'package-a',editorPackageTitle:'Unaccepted package name',
            editorPackageDescription:'Unaccepted package description',editorPackageParent:'parent-a',editorPackagePosition:'4'});
        if(removed){
            assert.equal(await page.locator('#editorPackage option:checked').textContent(),'editor.packageUnavailable');
            assert.equal(await page.locator('#editorPackageParent option:checked').textContent(),'editor.packageUnavailable');
        }
        assert.equal(await page.evaluate(()=>editor.hasDraft()),true,'The retained package fields must still be treated as an unaccepted draft');
        assert.equal(await page.evaluate(()=>packageCommands.length),0,'Cancel must not accept the preview');
    }finally{await page.close();}
});

test('editor Focus toolbar keeps the selected element and dirty form and sends no DOM event as an ID',async()=>{
    const page=await fixture();try{
        await page.evaluate(async()=>{
            const original=ArchitectureEditorApi.load;
            ArchitectureEditorApi.exportUrl=()=>'/exact-source-export';
            ArchitectureEditorApi.load=async(...args)=>{
                const view=await original(...args);
                view.model.elements=[{id:'one',title:'First',type:'capability',extensions:{}}];
                view.scene.nodes=[{id:'one',label:'First',x:10,y:10,width:230,height:86}];
                view.searchIndex=[{id:'one',text:'one first'}];
                return view;
            };
            window.editor=TaxonomyArchitectureEditor.mount(document.getElementById('architectureWorkingSource'));
            await editor.activate({kind:'working',repositoryId:'repo',workspaceScopeKey:'private-a',branch:'draft/a'});
            editor.select('one');window.focusCalls=[];window.discardPrompts=0;
            window.confirm=()=>{discardPrompts++;return false;};
        });
        await page.locator('#editorTitle').fill('Keep this draft');
        assert.equal(await page.locator('#editorUnfocus').isDisabled(),true);
        await page.locator('#editorFocus').click();
        assert.deepEqual(await page.evaluate(()=>focusCalls),[[]]);
        assert.equal(await page.locator('#editorUnfocus').isEnabled(),true);
        await page.locator('#editorUnfocus').click();
        assert.equal(await page.evaluate(()=>unfocusCalls),1);
        assert.equal(await page.locator('#editorUnfocus').isDisabled(),true);
        assert.equal(await page.evaluate(()=>editor.getSource().element),'one');
        assert.equal(await page.locator('#editorTitle').inputValue(),'Keep this draft');
        assert.equal(await page.evaluate(()=>discardPrompts),0);
        await page.evaluate(async()=>{editor.suspend();await editor.activate(editor.getSource());});
        assert.deepEqual(await page.evaluate(()=>diagramActivity),[true,false,true]);
    }finally{await page.close();}
});

test('checkpoint stays visibly busy until the confirmed stand finishes loading',async()=>{
    const page=await fixture();try{
        await page.evaluate(async()=>{
            const original=ArchitectureEditorApi.load;
            let reads=0;
            // The about:blank fixture has no secure-context UUID API; the command ID is incidental here.
            crypto.randomUUID=()=> '123e4567-e89b-42d3-a456-426614174000';
            window.beforeCheckpoint='a'.repeat(40);window.afterCheckpoint='b'.repeat(40);
            ArchitectureEditorApi.load=async(...args)=>{
                const next=await original(...args);
                next.document.context.commit=++reads===1?beforeCheckpoint:afterCheckpoint;
                next.document.versions=[{commitId:next.document.context.commit,author:'alice',message:'Checkpoint'}];
                if(reads>1)await new Promise(resolve=>{window.releaseCheckpointLoad=resolve;});
                return next;
            };
            ArchitectureEditorApi.checkpoint=()=>new Promise(resolve=>{window.acceptCheckpoint=()=>resolve({commitId:afterCheckpoint});});
            window.editor=TaxonomyArchitectureEditor.mount(document.getElementById('architectureWorkingSource'));
            await editor.activate({kind:'working',repositoryId:'repo',workspaceScopeKey:'private-a',branch:'draft/a'});
            window.historicalSource={...editor.getSource(),commit:beforeCheckpoint,revision:null};
        });
        await page.locator('#editorRationale').fill('Retain this architecture checkpoint');
        await page.locator('#editorCheckpoint').click();
        const pending=await page.evaluate(()=>({busy:document.getElementById('architectureEditor').getAttribute('aria-busy'),
            disabled:document.getElementById('editorCheckpoint').disabled,canLeave:editor.canLeave(historicalSource,{retain:false})}));
        assert.equal(pending.disabled,true,'The checkpoint request must be in progress: '+JSON.stringify(pending));
        assert.equal(pending.canLeave,false,'A running checkpoint must keep its navigation guard');
        assert.equal(pending.busy,'true','The surface must not claim readiness while the checkpoint blocks navigation');
        await page.evaluate(()=>acceptCheckpoint());
        await page.waitForFunction(()=>typeof releaseCheckpointLoad==='function');
        assert.equal(await page.locator('#architectureEditor').getAttribute('aria-busy'),'true','The accepted response is not yet the loaded stand');
        assert.equal(await page.evaluate(()=>editor.getData().document.context.commit),'a'.repeat(40));
        await page.evaluate(()=>releaseCheckpointLoad());
        await page.waitForFunction(()=>document.getElementById('architectureEditor').getAttribute('aria-busy')==='false');
        assert.equal(await page.evaluate(()=>editor.getData().document.context.commit),'b'.repeat(40));
        assert.equal(await page.locator('#editorCheckpoint').isEnabled(),true);
        assert.equal(await page.evaluate(()=>editor.canLeave(historicalSource,{retain:false})),true,'The confirmed loaded stand permits historical navigation');
    }finally{await page.close();}
});

test('an unpinned current working source reads the latest head while an exact retained revision preserves its draft',async()=>{
    const page=await fixture();try{
        await page.evaluate(async()=>{
            const original=ArchitectureEditorApi.load;
            window.headRevision='7';
            ArchitectureEditorApi.load=async(...args)=>{
                const view=await original(...args);
                if(args[1]===undefined || args[1]===null)view.document.context.revision=headRevision;
                return view;
            };
            window.editor=TaxonomyArchitectureEditor.mount(document.getElementById('architectureWorkingSource'));
            await editor.activate({kind:'working',repositoryId:'repo',workspaceScopeKey:'private-a',branch:'draft/a',revision:'7'});
            window.retainedSource=editor.getSource();window.headRevision='8';
        });
        await page.locator('#editorTitle').fill('Retain this unaccepted draft');
        await page.evaluate(async()=>{editor.suspend();await editor.activate(retainedSource);});
        assert.equal(await page.evaluate(()=>loaded.length),1,'An exact source return must retain its mounted form');
        assert.equal(await page.locator('#editorTitle').inputValue(),'Retain this unaccepted draft');
        await page.evaluate(()=>{
            window.currentSource={...retainedSource};delete currentSource.revision;delete currentSource.commit;
            window.confirm=()=>false;
        });
        assert.equal(await page.evaluate(()=>editor.canLeave(currentSource,{retain:false})),false,'Reading the current head must guard an unrelated form draft');
        assert.equal(await page.locator('#editorTitle').inputValue(),'Retain this unaccepted draft');
        await page.evaluate(async()=>{window.confirm=()=>true;if(editor.canLeave(currentSource,{retain:false}))await editor.activate(currentSource);});
        assert.equal(await page.evaluate(()=>loaded.length),2,'An unpinned current stand must perform a new authorized read');
        assert.equal(await page.evaluate(()=>editor.getSource().revision),'8');
        assert.equal(await page.evaluate(()=>loaded[1].revision==null),true);
    }finally{await page.close();}
});

test('history replay replaces the selected element without adding history and can clear selection',async()=>{
    const page=await fixture();try{
        await page.evaluate(async()=>{
            const original=ArchitectureEditorApi.load;
            ArchitectureEditorApi.exportUrl=()=>'/exact-source-export';
            ArchitectureEditorApi.load=async(...args)=>{const view=await original(...args);
                view.model.elements=[{id:'one',title:'First',type:'capability',extensions:{}},{id:'two',title:'Second',type:'capability',extensions:{}}];
                view.model.relations=[{sourceId:'one',targetId:'two',relationType:'SUPPORTS',status:'proposed',extensions:{}}];
                view.schema.relationTypes=['SUPPORTS'];
                view.searchIndex=view.model.elements.map(e=>({id:e.id,text:(e.id+' '+e.title).toLowerCase()}));return view;};
            window.editor=TaxonomyArchitectureEditor.mount(document.getElementById('architectureWorkingSource'));
            await editor.activate({kind:'working',repositoryId:'repo',workspaceScopeKey:'private-a',branch:'draft/a'});
            editor.select('one');editor.select('two');window.navigation=[];
            await editor.activate({...editor.getSource(),element:'one'});
        });
        assert.equal(await page.locator('#editorTitle').inputValue(),'First');
        assert.deepEqual(await page.evaluate(()=>navigation.map(item=>item.kind)),['replace']);
        assert.equal(await page.evaluate(()=>new URL(navigation.at(-1).url).searchParams.get('element')),'one');
        await page.evaluate(async()=>{const source=editor.getSource();delete source.element;window.navigation=[];await editor.activate(source);});
        assert.equal(await page.evaluate(()=>editor.getSource().element),null);
        assert.equal(await page.locator('#editorTitle').inputValue(),'');
        assert.deepEqual(await page.evaluate(()=>navigation.map(item=>item.kind)),['replace']);
        assert.equal(await page.evaluate(()=>new URL(navigation.at(-1).url).searchParams.has('element')),false);
        await page.locator('#editorTitle').fill('Unaccepted new element');await page.evaluate(()=>window.confirm=()=>false);
        assert.equal(await page.evaluate(()=>editor.canLeave({...editor.getSource(),element:'one'},{retain:false})),false);
        assert.equal(await page.locator('#editorTitle').inputValue(),'Unaccepted new element');
        await page.evaluate(()=>editor.select('one'));
        assert.equal(await page.locator('#editorTitle').inputValue(),'Unaccepted new element','Direct diagram/tree selection must preserve a declined draft');
        assert.equal(await page.evaluate(()=>editor.getSource().element),null);
        await page.evaluate(()=>{window.confirm=()=>true;editor.select('one');});
        assert.equal(await page.locator('#editorTitle').inputValue(),'First');
        await page.locator('#editorTitle').fill('Keep this edit');
        await page.evaluate(()=>{window.confirmCalls=0;window.confirm=()=>{confirmCalls++;return false;};});
        await page.locator('#editorTree [data-select-id="one"]').click();
        assert.equal(await page.locator('#editorTitle').inputValue(),'Keep this edit');
        assert.equal(await page.evaluate(()=>editor.hasDraft()),true);
        assert.equal(await page.evaluate(()=>confirmCalls),0,'Selecting the same element need not replace its form');
        await page.locator('#editorRelations button').first().click();
        assert.equal(await page.locator('#editorTitle').inputValue(),'Keep this edit');
        assert.equal(await page.locator('#editorRelationTarget').inputValue(),'');
        assert.equal(await page.evaluate(()=>confirmCalls),1,'Selecting a relation must guard replacement even for the same source element');
        await page.evaluate(()=>window.confirm=()=>true);await page.locator('#editorRelations button').first().click();
        assert.equal(await page.locator('#editorTitle').inputValue(),'First');
        assert.equal(await page.locator('#editorRelationTarget').inputValue(),'two');
        assert.equal(await page.evaluate(()=>editor.hasDraft()),false,'Selecting existing relation values is not an unaccepted edit');
    }finally{await page.close();}
});

test('architecture brief previews model-scoped values and drops an unsaved reference on workspace change', async () => {
    const page = await browser.newPage();
    try {
        const template = await readFile(path.join(resources, 'templates/architecture-editor.html'), 'utf8');
        await page.route('http://localhost/**', route => route.fulfill({contentType: 'text/html', body: '<main></main>'}));
        await page.goto('http://localhost/editor');
        await page.evaluate(html => {
            const source = new DOMParser().parseFromString(html, 'text/html').getElementById('editorBrief');
            document.querySelector('main').append(document.importNode(source, true));
        }, template);
        await page.addScriptTag({path: path.join(resources, 'static/js/architecture-brief.js')});
        await page.evaluate(() => {
            window.intents = [];
            window.brief = window.TaxonomyArchitectureBrief.create({t: key => key,
                stage: (intent, reason) => window.intents.push({intent, reason: reason.value})});
            window.show = (workspace, revision, present) => window.brief.render({
                document: {context: {repositoryId: 'repository', workspaceScopeKey: workspace, branch: 'draft', revision}},
                schema: {relationDomains: {USES: {}, DEPENDS_ON: {}}},
                architectureBrief: {present, version: present ? '1' : null, fields: present ? {objective: 'Registry', context: 'european'} : {}, references: []}
            }, true);
            window.show('A', 1, false);
            window.brief.setEnabled(true);
        });
        assert.equal(await page.locator('#editorBriefReferenceSave').isDisabled(), true);
        await page.locator('#editorBriefFields-objective').fill('Registry');
        await page.locator('#editorBriefFields-stakeholders').fill('Municipal services');
        await page.locator('#editorBriefFields-stage').selectOption('target');
        await page.locator('#editorBriefReason').fill('Agree the commission');
        await page.locator('#editorBriefSave').click();
        assert.deepEqual(await page.evaluate(() => window.intents[0]), {intent: {kind: 'SET_ARCHITECTURE_BRIEF',
            properties: {objective: 'Registry', stakeholders: 'Municipal services', stage: 'target'}}, reason: 'Agree the commission'});
        await page.evaluate(() => window.show('A', 2, true));
        assert.deepEqual(await page.locator('#editorBriefSources option').evaluateAll(items => items.map(item => item.value)),
            ['European Interoperability Reference Architecture (EIRA)']);
        await page.locator('#editorBriefReferenceFields-identifier').fill('Local decision');
        await page.locator('#editorBriefReferenceFields-edition').fill('2026');
        await page.locator('#editorBriefReferenceFields-section').fill('§ 4');
        await page.locator('#editorBriefReferenceFields-role').selectOption('binding');
        await page.locator('#editorBriefReferenceFields-scope').selectOption('architecture');
        await page.locator('#editorBriefReferenceFields-rule').selectOption('exclude-relation-v1');
        await page.locator('#editorBriefReferenceFields-relation').selectOption('USES');
        await page.locator('#editorBriefReferenceReason').fill('Record section 4');
        await page.locator('#editorBriefReferenceSave').click();
        const assignment = await page.evaluate(() => window.intents[1]);
        assert.match(assignment.intent.id, /^ref-/);
        assert.deepEqual(assignment.intent.properties, {identifier: 'Local decision', edition: '2026', section: '§ 4',
            role: 'binding', scope: 'architecture', rule: 'exclude-relation-v1', relation: 'USES'});
        await page.evaluate(() => window.show('B', 2, true));
        assert.equal(await page.locator('#editorBriefReferenceFields-identifier').inputValue(), '');
        assert.equal(await page.locator('#editorBriefReferenceReason').inputValue(), '');
        await page.evaluate(() => window.brief.setEnabled(false));
        assert.equal(await page.locator('#editorBriefSave').isDisabled(), true);
    } finally {
        await page.close();
    }
});

for (const scenario of ['lost response', 'late component receipt', 'history supersedes transport']) test(
    'guided ADMBw preserves the original reviewed operation: ' + scenario, async () => {
    const blockedNative = scenario !== 'lost response';
    const publishHistory = scenario === 'history supersedes transport';
    const page = await browser.newPage({viewport:{width:375,height:820}});
    const scope = {repositoryId:'repo',workspaceScopeKey:'__shared__',branch:'work',actor:'reviewer',revision:4,commit:'a'.repeat(40)};
    const fileHash = '1'.repeat(64), fingerprint = '2'.repeat(64), requirementHash = '3'.repeat(64);
    const calls = [], downloads = [];
    const counts = {total:1,represented:1,omitted:0};
    try {
        const template = await readFile(path.join(resources,'templates/architecture-editor.html'),'utf8');
        const panel = template.match(/<details id="editorAdmbwPreparation"[\s\S]+?(?=\s*<p id="editorMode")/);
        assert.ok(panel, 'The editor needs an accessible guided ADMBw form');
        let recoveryReads = 0, preflights = 0, lastPreview, journalReceipt, releaseAcceptance;
        const acceptanceGate = new Promise(resolve => { releaseAcceptance = resolve; });
        await page.route('https://admbw.test/**', async route => {
            const request = route.request(), url = new URL(request.url());
            if (!url.pathname.startsWith('/api/')) return route.fulfill({contentType:'text/html',
                body:`<main class="architecture-editor-surface">${panel[0]}</main>`});
            assert.equal(url.searchParams.get('workspaceId'),'__shared__');
            if (url.pathname.endsWith('/basis')) {
                assert.equal(request.postData(),'fixture QEA');
                return route.fulfill({json:{sha256:fileHash,projectGuid:'native',roots:[{guid:'root',name:'Model root'}],
                    references:[{guid:'cap',stereotype:'Capability',name:'Training capability',rootGuid:'root',packagePath:['Model root','Capabilities']},
                        {guid:'sub',stereotype:'OperationalRole',name:'Student',rootGuid:'root',packagePath:['Model root','School']},
                        {guid:'wrong',stereotype:'ServiceSpecification',name:'Ineligible',rootGuid:'root',packagePath:[]}]}});
            }
            if (url.pathname.includes('/admbw/operations/')) {
                recoveryReads++;
                assert.equal(request.method(),'GET');
                assert.ok(journalReceipt,'The server must have accepted the operation before lookup');
                assert.equal(url.pathname.split('/').at(-1), journalReceipt.id);
                return route.fulfill({json:{publication:journalReceipt.publication,
                    delivery:{viewId:'review-view',projectCode:'TRAIN',rootPackageGuid:'root',basisSha256:fileHash},
                    assessment:lastPreview.assessment,qeaIssues:lastPreview.qeaIssues}});
            }
            if (url.pathname.endsWith('.admbw.qea/preflight')) {
                preflights++;
                if (url.searchParams.get('requireCompleteCoverage') === 'true')
                    return route.fulfill({status:400,json:{code:'ADMBW_QEA_INCOMPLETE_COVERAGE',detail:'Omitted source objects'}});
                assert.equal(url.searchParams.get('commit'),'b'.repeat(40));
                assert.equal(url.searchParams.get('rootPackageGuid'),'root');
                return request.postData()==='fixture QEA'
                    ? route.fulfill({json:{commit:'b'.repeat(40),coverage:'PARTIAL'}})
                    : route.fulfill({status:400,json:{code:'INVALID_COMMAND',detail:'Basis SHA-256 differs'}});
            }
            if (url.pathname.endsWith('.admbw.qea')) {
                assert.equal(url.searchParams.get('commit'),'b'.repeat(40));
                assert.equal(url.searchParams.get('viewId'),'review-view');
                assert.equal(url.searchParams.get('rootPackageGuid'),'root');
                assert.equal(request.postData(),'fixture QEA');
                downloads.push(url);
                return route.fulfill({headers:{'Content-Type':'application/vnd.sparx.qea','X-Taxonomy-Commit':'b'.repeat(40)},body:'native fixture output'});
            }
            const form = await new Response(request.postDataBuffer(),{headers:{'Content-Type':request.headers()['content-type']}}).formData();
            const input = JSON.parse(await form.get('request').text());
            assert.equal(await form.get('basis').text(),'fixture QEA');
            assert.equal(request.headers()['if-match'],'"workspace-revision-4"');
            assert.equal(input.basisSha256,fileHash);
            calls.push([url.pathname,input]);
            if (url.pathname.endsWith('/preview')) return route.fulfill({json:lastPreview={context:scope,viewId:'review-view',
                fingerprint,requirementId:'req',requirementVersion:2,requirementContentHash:requirementHash,basisSha256:fileHash,
                notes:['Modeler review'],qeaIssues:blockedNative ? [{object:'element:resource-role',detail:'Native ResourceRole has no owned EA Part.'}] : [],changes:[{id:'element:service',before:'old service',after:'ServiceSpecification'}],
                assessment:{coverage:{sourceViewId:'review-view',status:'PARTIAL',elements:counts,relations:counts,requirements:counts,mappings:counts},capabilityToService:{status:'REVIEW_REQUIRED',issues:[],elements:[],connectors:[]},
                    requirementDerivation:{status:'REVIEW_REQUIRED',issues:[],elements:[],connectors:[]}}}});
            if (calls.filter(c=>c[0].endsWith('/accept')).length === 1) {
                return route.fulfill({status:202,json:{state:'CHECKPOINT_PENDING',context:{...scope,revision:5}}});
            }
            journalReceipt = {id:input.metadata.commandId, publication:{state:'CHECKPOINTED',
                context:{...scope,revision:5,commit:'b'.repeat(40)},checkpoint:{commitId:'b'.repeat(40)}}};
            if (!blockedNative) return route.fulfill({status:503,json:{detail:'Response lost'}});
            await page.evaluate(() => { window.fixtureRetryJournaled = true; });
            await acceptanceGate;
            return route.fulfill({json:journalReceipt.publication});
        });
        await page.goto('https://admbw.test/');
        async function startPage(currentRevision = 4) {
            await page.addStyleTag({path:path.join(resources,'static/css/architecture-editor.css')});
            await page.evaluate(() => { window.TaxonomyI18n={resolveUrl:p=>p,t:(k,...args)=>[k,...args].join(' ')}; });
            if (publishHistory) await page.addScriptTag({path:path.join(resources,'static/js/shared/application-chrome.js')});
            for (const script of ['api/taxonomy-api-client.js','api/architecture-editor-api.js','architecture-admbw-coverage.js','architecture-admbw-preparation.js']) {
                await page.addScriptTag({path:path.join(resources,'static/js',script)});
            }
            await page.evaluate(({scope, currentRevision}) => {
                Object.defineProperty(scope,'workspaceId',{value:'__shared__'});
                const view = {mayEdit:true,document:{context:scope,source:'WORKSPACE_REVISION',projectionState:'READY'},
                    model:{elements:[{id:'svc',title:'Learning service',type:'COIService'}],requirements:[{
                        id:'req',title:'Training',text:'Provide\r\ntraining.\r\n' + 'A\r\n'.repeat(2700)}]}};
                window.guided = TaxonomyAdmbwPreparation.create({root:document,api:ArchitectureEditorApi,t:TaxonomyI18n.t,
                    report:(error,target)=>{ window.lastErrorCode=error.code; target.textContent=error.message; },
                    onAccepted:r=>{window.receipt=r;}});
                function display(next) {
                    const c = next.document.context;
                    window.TaxonomyAppChrome?.updateContext({architecture:{repositoryId:c.repositoryId,
                        workspaceId:c.workspaceId ?? c.workspaceScopeKey, workspaceScopeKey:c.workspaceScopeKey,branch:c.branch,
                        revision:c.revision,commit:c.commit,modelStand:'Revision ' + c.revision + ' · ' + c.commit.slice(0,12)},
                        editable:next.mayEdit,source:null}, 'working');
                    window.guided.update(next,true);
                }
                function showRevision(revision, historical, commit = scope.commit) {
                    const context = {...scope, revision, commit};
                    Object.defineProperty(context,'workspaceId',{value:scope.workspaceId});
                    display({...view,mayEdit:!historical,document:{...view.document,context,
                        projectionState:historical ? 'HISTORICAL' : 'READY'}});
                }
                window.showOtherWorkspace = () => display({...view,document:{...view.document,
                    context:{...scope,workspaceScopeKey:'other-workspace'}}});
                window.showHistory = () => showRevision(2,true);
                window.advance = () => showRevision(5,false);
                showRevision(currentRevision,false,currentRevision === 5 ? 'b'.repeat(40) : scope.commit);
            },{scope, currentRevision});
        }
        await startPage();
        await page.locator('#editorAdmbwPreparation summary').first().click();
        assert.equal(await page.locator('#prepService').inputValue(),'svc');
        assert.equal(await page.locator('#prepRequirement').inputValue(),'req');
        await page.locator('#prepBasis').setInputFiles({name:'test.qea',mimeType:'application/vnd.sparx.qea',buffer:Buffer.from('fixture QEA')});
        await page.locator('#prepInspect').click();
        await page.locator('#prepRoot').selectOption('root');
        await page.locator('#prepCapability').selectOption('cap');
        assert.match(await page.locator('#prepCapability option:checked').innerText(),/Training capability.*Capabilities/);
        assert.equal(await page.locator('#prepCapability option[value="wrong"]').count(),0);
        await page.locator('#prepSubject').selectOption('sub');
        await page.locator('#prepType').selectOption('FunctionalRequirement');
        await page.locator('#prepProject').fill('TRAIN');
        await page.locator('#prepConstraint').fill('Provide access to training.');
        await page.locator('#prepRationale').fill('Reviewed source and native requirements.');
        await page.locator('#prepUseSelection').click();
        assert.equal(await page.locator('#prepStatus').innerText(),'editor.prep.selectQuote');
        await page.locator('#prepSource').evaluate(field => field.setSelectionRange(0, field.value.length));
        await page.locator('#prepUseSelection').click();
        assert.equal(await page.locator('#prepStatus').innerText(),'editor.prep.selectionTooLong');
        assert.equal(await page.locator('#prepQuote').inputValue(),'');
        // Populate the oversized multiline paste as a single edit before checking native form validation.
        await page.locator('#prepQuote').evaluate((field, text) => {
            field.value = text;
            field.dispatchEvent(new InputEvent('input', {bubbles:true,inputType:'insertFromPaste',data:text}));
        }, await page.locator('#prepSource').inputValue());
        await page.locator('#prepPreview').click();
        assert.equal(await page.locator('#prepQuote').evaluate(field => field.validationMessage),'editor.prep.selectionTooLong');
        assert.equal(calls.length,0);
        await page.locator('#prepSource').evaluate(field => field.setSelectionRange(0, 'Provide\ntraining.'.length));
        await page.locator('#prepUseSelection').click();
        assert.equal(await page.locator('#prepQuote').inputValue(),'Provide\ntraining.');
        await page.locator('#prepPreview').click();
        await page.locator('#prepReview').waitFor();
        assert.match(await page.locator('#prepRelationshipSummary').innerText(),/Learning service.*Training capability/);
        assert.match(await page.locator('#prepDerivationSummary').innerText(),/Training.*2.*FunctionalRequirement.*Student/);
        assert.equal(await page.locator('#prepConstraintSummary').innerText(),'Provide access to training.');
        assert.equal(await page.locator('#prepEvidenceQuote').textContent(),'Provide\r\ntraining.');
        const technical = page.locator('#prepResult > details');
        assert.equal(await technical.getAttribute('open'),null);
        assert.doesNotMatch(await page.locator('#prepResult').innerText(),new RegExp(requirementHash));
        await technical.locator(':scope > summary').click();
        assert.match(await technical.innerText(),new RegExp(requirementHash));
        assert.equal(await page.evaluate(()=>document.documentElement.scrollWidth <= document.documentElement.clientWidth),true,
            'The source paths, hashes, coverage and controls must fit a 375px viewport');
        assert.deepEqual(await page.locator('#prepResult .editor-admbw-profile h4').allTextContents(), ['C1–S1', 'R7']);
        if (blockedNative) assert.match(await page.locator('#prepResult').innerText(),/element:resource-role.*no owned EA Part/);
        assert.equal(await page.locator('#prepAccept').isEnabled(),false);
        const review = page.locator('#prepReview .editor-check');
        assert.deepEqual(await review.evaluateAll(items => items.map(label => {
            const box = label.querySelector('input').getBoundingClientRect();
            const text = label.querySelector('span').getBoundingClientRect();
            const gap = text.left - box.right;
            return box.width < 25 && gap > 0 && gap < 16 && text.top >= box.top - 8 && text.top < box.bottom;
        })), [true, true], 'Checkbox and label start on the same line');
        await review.nth(0).locator('span').click();
        assert.equal(await page.locator('#prepAccept').isEnabled(),false);
        await review.nth(1).locator('span').click();
        assert.equal(await page.locator('#prepAccept').isEnabled(),true);
        await page.locator('#prepConstraint').fill('Provide access to assigned training.');
        assert.equal(await page.locator('#prepAccept').isEnabled(),false);
        await page.locator('#prepPreview').click();
        await page.locator('#prepRelationshipReviewed').check();
        await page.locator('#prepDerivationReviewed').check();
        await page.locator('#prepAccept').click();
        await page.locator('#prepRetry').waitFor();
        assert.equal(await page.locator('#prepAssessment').isVisible(),false);
        await page.evaluate(()=>window.showOtherWorkspace());
        assert.equal(await page.locator('#prepRetry').isVisible(),false);
        assert.equal(await page.locator('#prepReceipt').innerText(),'');
        assert.equal(await page.locator('#prepRationale').inputValue(),'');
        await page.evaluate(()=>window.advance());
        await page.locator('#prepRetry').click();
        if (blockedNative) {
            await page.waitForFunction(() => window.fixtureRetryJournaled === true, null, {timeout:4000});
            assert.ok(journalReceipt, 'The retried accept must reach the journal before navigation');
            await page.evaluate(()=>window.showHistory());
            assert.equal(await page.locator('#editorAdmbwPreparation').isVisible(),false);
            releaseAcceptance();
            await page.waitForFunction(state=>document.querySelector('#prepReceipt').textContent.includes(state),
                publishHistory ? 'UNKNOWN' : 'CHECKPOINTED');
            assert.equal(await page.evaluate(()=>window.receipt),undefined, 'A late receipt must keep the historical revision selected');
            if (publishHistory) {
                assert.equal(await page.evaluate(()=>window.lastErrorCode),'ABORTED');
                assert.equal(await page.evaluate(()=>TaxonomyAppChrome.getContext().architecture.revision),2);
                assert.equal(recoveryReads,0,'Historical selection must not trigger receipt recovery');
            } else await page.evaluate(()=>window.advance());
        } else await page.waitForFunction(()=>document.querySelector('#prepReceipt').textContent.includes('UNKNOWN'));
        if (publishHistory || !blockedNative) {
            const saved = await page.evaluate(()=>JSON.stringify(sessionStorage));
            assert.ok(saved.includes(calls.find(([p])=>p.endsWith('/accept'))[1].metadata.commandId));
            assert.doesNotMatch(saved,/training|fixture QEA|Learning service|relationshipReviewed/i);
            const submitted = calls.filter(([p])=>p.endsWith('/accept')).length;
            await page.reload();
            await startPage(5);
            await page.locator('#editorAdmbwPreparation summary').first().click();
            await page.locator('#prepAssessment').waitFor();
            assert.equal(recoveryReads,1);
            assert.equal(calls.filter(([p])=>p.endsWith('/accept')).length,submitted,'Reload must use the journal receipt without submitting again');
        }
        const accepted=calls.filter(c=>c[0].endsWith('/accept'));
        assert.equal(accepted.length,2);
        assert.deepEqual(accepted[0][1],accepted[1][1]);
        assert.equal(accepted[0][1].selection.evidenceQuote,'Provide\r\ntraining.');
        assert.equal(accepted[0][1].relationshipReviewed,true);
        assert.equal(accepted[0][1].derivationReviewed,true);
        assert.equal(accepted[0][1].previewFingerprint,fingerprint);
        const assessmentLink = page.locator('#prepAssessment');
        assert.equal(await assessmentLink.isVisible(),true);
        const assessment = new URL(await assessmentLink.evaluate(link => link.href));
        assert.equal(assessment.pathname,'/api/architecture/editor.admbw.json');
        assert.equal(assessment.searchParams.get('workspaceId'),'__shared__');
        assert.equal(assessment.searchParams.get('commit'),'b'.repeat(40));
        assert.equal(assessment.searchParams.get('projectCode'),'TRAIN');
        assert.equal(assessment.searchParams.get('viewId'),'review-view');
        if (blockedNative) {
            assert.equal(await page.locator('#prepDownload').isVisible(),false);
            assert.equal(downloads.length,0);
            return;
        }
        const restoredFile = page.locator('#prepDeliveryBasis');
        assert.equal(await page.locator('#prepDownload').isEnabled(),false);
        await restoredFile.setInputFiles({name:'wrong.qea',mimeType:'application/vnd.sparx.qea',buffer:Buffer.from('wrong')});
        await page.locator('#prepPreflight').click();
        await page.waitForFunction(()=>document.querySelector('#prepStatus').textContent.includes('SHA-256'));
        assert.equal(await page.locator('#prepDownload').isEnabled(),false);
        await restoredFile.setInputFiles({name:'basis.qea',mimeType:'application/vnd.sparx.qea',buffer:Buffer.from('fixture QEA')});
        await page.locator('#prepPreflight').click();
        await page.waitForFunction(()=>!document.querySelector('#prepDownload').disabled);
        assert.equal(preflights,2);
        await page.locator('#prepWholeCheckpoint').check();
        assert.equal(await page.locator('#prepDownload').isEnabled(), false);
        await page.locator('#prepPreflight').click();
        await page.waitForFunction(() => !document.querySelector('#prepPreflight').disabled);
        assert.equal(await page.locator('#prepDownload').isEnabled(), false);
        await page.locator('#prepWholeCheckpoint').uncheck();
        await page.locator('#prepPreflight').click();
        await page.waitForFunction(() => !document.querySelector('#prepDownload').disabled);
        assert.equal(preflights,4);
        assert.equal(calls.filter(([p])=>p.endsWith('/accept')).length,2);
        const download=page.waitForEvent('download');
        await page.locator('#prepDownload').click();
        assert.equal((await download).suggestedFilename(),'TRAIN-admbw.qea');
        assert.equal(downloads.length,1);
    } finally {await page.close();}
});

// Installed dataset choices, version pins and command receipts cross the real lifecycle API boundary.
async function datasetFixture({providers = [{id:'demo/civil',name:'Civil processes'}], added = 2, architectures = []} = {}) {
    const page = await browser.newPage();
    const writes = [], errors = [];
    const context = {repositoryId:'civil',workspaceScopeKey:'copy',branch:'draft',commit:'a'.repeat(40),revision:7,actor:'owner',writeMode:'PRIVATE_WORKSPACE'};
    const hash = 'f'.repeat(64);
    let revision = 7, holdImport, releaseImport;
    page.on('pageerror', error => errors.push(error.message));
    await page.route('https://dataset.test/**', async route => {
        const request = route.request(), url = new URL(request.url());
        if (request.resourceType() === 'document') return route.fulfill({contentType:'text/html',body:'<section id="architectureLifecycle"></section>'});
        const json = value => route.fulfill({json:value});
        if (url.pathname.endsWith('/data-providers')) return json(providers);
        if (url.pathname === '/api/architecture/lifecycle') {
            const historical = url.searchParams.has('commit');
            return json({context:{...context,revision},source:historical?'GIT_CHECKPOINT':'WORKSPACE_REVISION',
                projectionState:historical?'HISTORICAL':'READY',mayEdit:!historical,projects:[],requirements:[],dependencies:[]});
        }
        if (request.method() === 'GET' && url.pathname.endsWith('/architectures')) return json(architectures);
        if (request.method() === 'POST') {
            const body = request.postDataJSON();
            writes.push({path:url.pathname,query:url.searchParams,body,headers:request.headers()});
            if (url.pathname.endsWith('/preview')) return json({context:{...context,revision},datasetHash:hash,added,existing:1});
            if (url.pathname.endsWith('/import')) {
                if (holdImport) await holdImport;
                return json({context:{...context,revision:++revision},state:'CHECKPOINTED'});
            }
            if (url.pathname.endsWith('/architectures')) return json({repositoryId:'created',lifecycleState:'PROVISIONING'});
        }
        return json([]);
    });
    await page.goto('https://dataset.test/?repositoryId=civil&workspaceId=copy&branch=draft');
    await page.evaluate(context => {
        let scope = context;
        window.TaxonomyI18n = {ready:()=>Promise.resolve(),t:(key,...args)=>[key,...args].join(' '),resolveUrl:path=>path,getLocale:()=> 'de'};
        window.TaxonomyAppChrome = {getContext:()=>({}),updateContext(){},refreshNavigation(){}};
        window.TaxonomyArchitectureWorkflow = {getScope:()=>scope,setScope:value=>{scope=value;}};
    }, context);
    await installBrowserApiFixture(page,resources);
    await page.addScriptTag({path:path.join(resources,'static/js/api/architecture-lifecycle-api.js')});
    await page.addScriptTag({path:path.join(resources,'static/js/shared/architecture-lifecycle.js')});
    await page.evaluate(()=>TaxonomyArchitectureLifecycle.ready());
    await page.locator('#architectureLifecycle summary').click();
    return {page, writes, hash, context, hold(){holdImport=new Promise(resolve=>{releaseImport=resolve;});},
        release(){releaseImport?.();}, setRevision(value){revision=value;}, close:async()=>{releaseImport?.();await page.close();assert.deepEqual(errors,[]);}};
}

for (const installed of [true, false]) test(`new architecture keeps the selected dataset explicit with installed providers=${installed}`, async () => {
    const f = await datasetFixture(installed ? {} : {providers:[]});
    const {page} = f;
    try {
        if (installed) await page.locator('#lifecycleProjectDataButton').waitFor({state:'visible'});
        else assert.ok(await page.locator('#lifecycleProjectDataButton').isHidden());
        await page.locator('[data-lifecycle-new-architecture]').click();
        await page.locator('#lifecycleArchitectureName').fill('Civil project');
        const selector = page.locator('#lifecycleArchitectureDataset');
        if (installed) {
            await selector.waitFor({state:'visible'});
            assert.equal(await selector.inputValue(), '');
            await selector.selectOption('demo/civil');
        } else assert.ok(await selector.isHidden());
        const sent = page.waitForResponse(r=>new URL(r.url()).pathname.endsWith('/architectures') && r.request().method()==='POST');
        await page.locator('#lifecycleArchitectureCreate').evaluate(button=>{button.click();button.click();});
        await sent;
        const [write] = f.writes;
        assert.equal(f.writes.length,1);
        assert.equal(write.body.displayName,'Civil project');
        assert.equal(write.body.projectDataProvider,installed ? 'demo/civil' : undefined);
    } finally {await f.close();}
});

test('dataset reimport binds the reviewed hash and exact revision to a single confirmed write', async () => {
    const f = await datasetFixture();
    const {page} = f;
    try {
        await page.locator('#lifecycleProjectDataButton').click();
        const reason = page.locator('#lifecycleImportDatasetReason'), preview = page.locator('#lifecycleProjectDataPreview');
        const apply = page.locator('#lifecycleProjectDataAccept');
        assert.ok(await apply.isHidden());
        await preview.click();
        assert.equal(f.writes.length,0,'The required rationale is empty');
        await reason.fill('Review the archived catalogue');
        await preview.click(); await apply.waitFor({state:'visible'});
        await reason.fill('Review the current source');
        assert.ok(await apply.isHidden(),'Edited input needs its own preview');
        await preview.click(); await apply.waitFor({state:'visible'});
        const confirmed = page.waitForRequest(r=>new URL(r.url()).pathname.endsWith('/project-data/import'));
        f.hold(); await apply.evaluate(button=>{button.click();button.click();}); await confirmed;
        assert.ok(await apply.isDisabled());
        f.release(); await page.locator('#lifecycleProjectDataDialog').waitFor({state:'detached'});
        const [first, reviewed, accepted] = f.writes;
        assert.deepEqual(f.writes.map(w=>w.path.split('/').pop()),['preview','preview','import']);
        assert.equal(first.body.provider,'demo/civil');
        assert.notEqual(first.body.metadata.commandId,reviewed.body.metadata.commandId);
        assert.deepEqual(accepted.body,{...reviewed.body,datasetHash:f.hash});
        assert.equal(accepted.body.metadata.rationale,'Review the current source');
        assert.equal(accepted.headers['if-match'],'"workspace-revision-7"');
        assert.equal(accepted.query.get('repositoryId'),'civil');
        assert.equal(accepted.query.get('workspaceId'),'copy');
        assert.equal(accepted.query.get('branch'),'draft');
    } finally {await f.close();}
});

test('dataset review cannot reapply an unchanged import or write to a replaced model stand', async () => {
    for (const added of [0, 1]) {
        const f = await datasetFixture({added});
        const {page} = f;
        try {
            await page.locator('#lifecycleProjectDataButton').click();
            await page.locator('#lifecycleImportDatasetReason').fill('Check exact stand');
            const preview = page.locator('#lifecycleProjectDataPreview'), apply = page.locator('#lifecycleProjectDataAccept');
            await preview.click(); await page.getByText(`lifecycle.dataset.review ${added} 1`,{exact:true}).waitFor();
            if (added===0) assert.ok(await apply.isHidden());
            else {
                assert.ok(await apply.isVisible());
                f.setRevision(8);
                await page.evaluate(ctx=>TaxonomyArchitectureLifecycle.refresh(ctx,null),f.context);
                assert.ok(await apply.isHidden()); assert.ok(await preview.isDisabled());
                await page.locator('#lifecycleProjectDataDialog [data-lifecycle-close]').click();
                await page.evaluate(ctx=>TaxonomyArchitectureLifecycle.refresh(ctx,ctx.commit),f.context);
                assert.ok(await page.locator('#lifecycleProjectDataButton').isDisabled());
            }
            assert.equal(f.writes.length,1);
        } finally {await f.close();}
    }
});

// Recovery must show the dataset retained on the failed project, even after the available choice changes.
test('dataset recovery displays the actual original provider when it is no longer installed', async () => {
    const saved = {repositoryId:'failed', displayName:'Recovered project', slug:'recover-civil', description:'Saved source',
        owned:true, lifecycleState:'FAILED', projectDataProvider:'former/original'};
    const f = await datasetFixture({architectures:[saved]});
    const {page} = f;
    try {
        await page.locator('[data-lifecycle-new-architecture]').click();
        const selector = page.locator('#lifecycleArchitectureDataset');
        await selector.selectOption('demo/civil');
        const submitted = page.waitForResponse(r=>new URL(r.url()).pathname.endsWith('/architectures') && r.request().method()==='POST');
        await page.locator('[data-lifecycle-recover-architecture="failed"]').click(); await submitted;
        assert.equal(f.writes[0].body.projectDataProvider,saved.projectDataProvider);
        assert.equal(await selector.inputValue(),saved.projectDataProvider);
        assert.ok(await selector.isVisible()); assert.ok(await selector.isDisabled());
    } finally {await f.close();}
});

test('same-named projects recover their own personal copy after either creation response is lost', async () => {
    const title = 'Bürgeranträge', projects = [], copies = [], attempts = [];
    for (const project of ['one','two']) {
        const f = await datasetFixture();
        const {page} = f;
        try {
            await page.route(url => url.pathname.endsWith('/architectures') || url.pathname.endsWith('/workspaces'), async route => {
                const request = route.request(), path = new URL(request.url()).pathname;
                if (path.endsWith('/architectures')) {
                    if (request.method() === 'GET') return route.fulfill({json:projects});
                    const body = request.postDataJSON();
                    const created = {...body, repositoryId:project, defaultBranch:'draft', owned:true, lifecycleState:'ACTIVE'};
                    projects.push(created);
                    return route.fulfill({status:201,json:created});
                }
                if (request.method() === 'GET') {
                    assert.equal(path,'/api/architecture/lifecycle/architectures/' + project + '/workspaces');
                    const otherBranch = {sourceRepositoryId:project,sourceBranch:'another',currentBranch:'draft',displayName:title,workspaceId:'wrong'};
                    return route.fulfill({json:[otherBranch,...copies.filter(copy => copy.sourceRepositoryId === project)]});
                }
                assert.equal(path,'/api/architecture/editor/workspaces');
                const body = request.postDataJSON();
                attempts.push([body.repositoryId,body.displayName]);
                if (copies.some(copy => copy.displayName === body.displayName))
                    return route.fulfill({status:409,json:{code:'WORKSPACE_NAME_CONFLICT',detail:'Name already in use.'}});
                copies.push({sourceRepositoryId:body.repositoryId,sourceBranch:body.branch,currentBranch:'draft',displayName:body.displayName,
                    workspaceId:'copy-' + body.repositoryId,provisioningStatus:'READY'});
                return route.fulfill({status:503,json:{detail:'Workspace response lost.'}});
            });
            await page.locator('[data-lifecycle-new-architecture]').click();
            await page.locator('#lifecycleArchitectureName').fill(title);
            const create = page.locator('#lifecycleArchitectureCreate');
            await create.click();
            await page.getByText('Workspace response lost.',{exact:true}).waitFor();
            await create.click();
            await page.waitForURL(url => url.pathname === '/architecture/editor');
            const opened = new URL(page.url()).searchParams;
            assert.equal(opened.get('repositoryId'),project);
            assert.equal(opened.get('workspaceId'),'copy-' + project);
            assert.equal(opened.get('branch'),'draft');
        } finally {await f.close();}
    }
    assert.deepEqual(attempts,[['one',title],['two',title],['two',title + ' (two)']]);
    assert.deepEqual(projects.map(item => item.displayName),[title,title]);
    assert.equal(new Set(projects.map(item => item.slug)).size,2);
    assert.equal(copies.length,2);
});

test('working-copy fallback requires the specific name conflict and fits the API limit for a recovered title', async () => {
    const title = 'B'.repeat(215) + '🚀' + 'Z'.repeat(38);
    const id = '9f479645-04da-46bf-a581-94bfa3ecb7aa';
    const saved = {repositoryId:id,displayName:title,slug:'recovered',description:'',owned:true,lifecycleState:'FAILED',defaultBranch:'draft'};
    const f = await datasetFixture({architectures:[saved]});
    const {page} = f, attempts = [];
    try {
        await page.route(url => url.pathname.endsWith('/architectures') || url.pathname.endsWith('/workspaces'), async route => {
            const request = route.request(), path = new URL(request.url()).pathname;
            if (path.endsWith('/architectures'))
                return route.fulfill({json:request.method() === 'GET' ? [saved] : {...saved,lifecycleState:'ACTIVE'}});
            if (request.method() === 'GET') return route.fulfill({json:[]});
            attempts.push(request.postDataJSON().displayName);
            if (attempts.length === 1) return route.fulfill({status:409,json:{code:'SOURCE_CHANGED',detail:'Source changed.'}});
            if (attempts.length === 2) return route.fulfill({status:409,json:{code:'WORKSPACE_NAME_CONFLICT'}});
            return route.fulfill({status:201,json:{workspaceId:'bounded-copy',currentBranch:'draft'}});
        });
        await page.locator('[data-lifecycle-new-architecture]').click();
        await page.locator('[data-lifecycle-recover-architecture]').click();
        await page.getByText('Source changed.',{exact:true}).waitFor();
        assert.deepEqual(attempts,[title]);
        await page.locator('#lifecycleArchitectureCreate').click();
        await page.waitForURL(url => url.pathname === '/architecture/editor' && url.searchParams.get('workspaceId') === 'bounded-copy');
        assert.deepEqual(attempts,[title,title,'B'.repeat(215) + ' (' + id + ')']);
        assert.ok(attempts.at(-1).length <= 255);
    } finally {await f.close();}
});

test('architecture brief stages the ADMBw rule only for a binding whole-architecture reference', async t => {
    const page = await browser.newPage();
    t.after(() => page.close());
    await page.route('http://localhost/brief', route => route.fulfill({contentType: 'text/html', body: '<html></html>'}));
    await page.goto('http://localhost/brief');
    const template = await readFile(path.join(resources, 'templates/architecture-editor.html'), 'utf8');
    await page.evaluate(html => {
        const documentTemplate = new DOMParser().parseFromString(html, 'text/html');
        document.body.append(documentTemplate.querySelector('#editorBrief'));
    }, template);
    await page.addScriptTag({path: path.join(resources, 'static/js/architecture-brief.js')});
    await page.evaluate(() => {
        const panel = TaxonomyArchitectureBrief.create({t: key => key, stage: command => { window.staged = command; }});
        const savedExclusion = {id: 'earlier-rule', values: {role: 'binding', scope: 'architecture',
            identifier: 'Earlier direction', edition: '2025', section: '3.1', rule: 'exclude-relation-v1', relation: 'USES'}};
        const savedProfile = {id: 'profile', values: {role: 'binding', scope: 'architecture',
            identifier: 'ADMBw', edition: '2026.05', section: 'C1-S1', rule: 'admbw-2026.05-fffmlv-2.0-c1-s1-r7'}};
        panel.render({
            document: {context: {repositoryId: 'repository', branch: 'main'}, source: 'WORKSPACE_REVISION', projectionState: 'READY'},
            architectureBrief: {present: true, version: '1', fields: {objective: 'Deliver architecture'}, references: [savedExclusion, savedProfile]},
            schema: {relationDomains: {FULFILLS: {}, REALIZES: {}}}
        });
        panel.setEnabled(true);
    });

    const field = name => page.locator('#editorBriefReferenceFields-' + name);
    assert.ok(await field('rule').isDisabled());
    await page.locator('#editorBriefAdmbwPreset').click();
    assert.equal(await page.locator('#editorBriefReference').inputValue(), 'profile');
    assert.equal(await field('edition').inputValue(), '2026.05');
    assert.equal(await page.evaluate(() => window.staged), undefined);
    await page.locator('#editorBriefWholeAdmbwPreset').click();
    assert.equal(await page.locator('#editorBriefReference').inputValue(), '');
    assert.equal(await field('rule').inputValue(), 'admbw-2026.05-fffmlv-2.0-c1-s1-r7-whole-checkpoint');
    assert.ok((await field('section').inputValue()).includes('R7'));
    page.once('dialog', dialog => dialog.accept());
    // Existing exclusions remain editable even if the selected profile hides that catalogue type.
    await page.locator('#editorBriefReference').selectOption('earlier-rule');
    assert.equal(await field('relation').inputValue(), 'USES');
    await page.locator('#editorBriefReferenceReason').fill('Confirm the retained exclusion');
    await page.locator('#editorBriefReferenceSave').click();
    assert.equal(await page.evaluate(() => window.staged.properties.relation), 'USES');
    const rule = 'admbw-2026.05-fffmlv-2.0-c1-s1-r7';
    await field('rule').selectOption(rule);
    assert.ok(await field('relation').isDisabled());
    assert.ok(await field('edition').evaluate(input => input.required));
    assert.ok(await field('section').evaluate(input => input.required));
    await field('identifier').fill('Architecture commission');
    await field('edition').fill('2026');
    await field('section').fill('4.2');
    await page.locator('#editorBriefReferenceReason').fill('Apply commissioned relationship profile');
    await page.locator('#editorBriefReferenceSave').click();
    const command = await page.evaluate(() => window.staged);
    assert.equal(command.kind, 'SET_ARCHITECTURE_REFERENCE');
    assert.deepEqual(command.properties, {
        role: 'binding', scope: 'architecture', rule, identifier: 'Architecture commission', edition: '2026', section: '4.2'
    });
    await field('role').selectOption('guidance');
    assert.equal(await field('rule').inputValue(), '');
    assert.ok(await field('rule').isDisabled());
});
