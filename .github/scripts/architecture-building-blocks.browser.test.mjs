import test from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {resolve} from 'node:path';
import {chromium} from 'playwright';

const resources = resolve(process.env.TAXONOMY_TEST_RESOURCE_ROOT || 'taxonomy-app/src/main/resources');

async function fixture(run) {
    const browser = await chromium.launch({headless:true, executablePath:process.env.CHROMIUM_EXECUTABLE,
        args:['--no-sandbox', '--disable-dev-shm-usage']});
    try {
        const page = await browser.newPage();
        await page.setContent('<main id="fixture" class="architecture-editor-surface"></main>');
        await page.evaluate(html => {
            const panel = new DOMParser().parseFromString(html, 'text/html').getElementById('editorBuildingBlocksPanel');
            if (panel) document.getElementById('fixture').append(panel);
        }, await readFile(resolve(resources, 'templates/architecture-editor.html'), 'utf8'));
        assert.equal(await page.locator('#editorBuildingBlocksPanel').count(), 1, 'editor offers building-block publication and reuse');
        await page.addStyleTag({path:resolve(resources,'static/css/architecture-editor.css')});
        await page.addScriptTag({path:resolve(resources, 'static/js/architecture-building-blocks.js')});
        await page.evaluate(() => {
            const context = {repositoryId:'target', workspaceId:'private', workspaceScopeKey:'private',
                branch:'draft', actor:'alice', revision:7, commit:'1'.repeat(40),writeMode:'PRIVATE_WORKSPACE'};
            const elements = [{id:'service', type:'ApplicationService', title:'Existing service'},
                {id:'record', type:'DataObject', title:'Record'}, {id:'other', type:'Capability', title:'Other type'}];
            window.blockView = {mayEdit:true, document:{source:'WORKSPACE_REVISION',projectionState:'READY',context},
                model:{elements, relations:[{sourceId:'service',relationType:'ACCESS',targetId:'record'}],
                    organizations:[{id:'city',title:'City'}]}, displayTitles:{}};
            window.blockCalls = []; window.blockAccepts = [];
            const capture = (name, request) => window.blockCalls.push({name,request});
            const preview = (name, request) => {
                capture(name, request);
                return {fingerprint:'f'.repeat(64), conflicts:[], source:request.source, instanceId:request.instanceId,
                    preview:{context:request.context,change:{changes:[{id:'element:installed',before:null,after:'Proposed element'}]}}};
            };
            window.blockApi = {
                buildingBlockSources:async () => [{repositoryId:'source',displayName:'Shared architecture',defaultBranch:'main'}],
                buildingBlockInstallations:async () => ({installations:[{instanceId:'installed',
                    source:{repositoryId:'source',branch:'main',commit:'2'.repeat(40),blockId:'portal',version:'1',digest:'a'.repeat(64)},
                    interfaceBindings:{boundary:'service'},elementIds:{boundary:'service',worker:'installed.worker'}}],
                    policies:[{targetOrganizationId:'city',ruleOrganizationId:'city',repositoryId:'source',blockId:'portal',mode:'REQUIRE'}],
                    obligations:[{policy:{targetOrganizationId:'city',ruleOrganizationId:'city',repositoryId:'source',blockId:'portal',mode:'REQUIRE'},fulfilled:false,instanceIds:[]}]}),
                buildingBlockCatalogue:async (scope, source) => {
                    capture('catalogue', source);
                    return {repositoryId:source.sourceRepositoryId,branch:source.sourceBranch,commit:source.sourceCommit || '3'.repeat(40),
                        blocks:[{blockId:'portal',version:'2',title:'Reusable portal',description:'Source description',digest:'b'.repeat(64),
                            elements:[{id:'boundary',type:'ApplicationService',title:'Portal interface'},{id:'worker',type:'ApplicationService',title:'Worker'}],
                            relations:[{sourceId:'boundary',relationType:'SERVES',targetId:'worker'}],interfaceElementIds:['boundary']}]};
                },
                previewBuildingBlockPublication:async request => preview('publication-preview',request),
                publishBuildingBlock:async request => { capture('publication-accept',request); return {accepted:{context:{...request.context,revision:8}}}; },
                previewBuildingBlockInstallation:async request => preview('installation-preview',request),
                installBuildingBlock:async request => { capture('installation-accept',request); return {accepted:{context:{...request.context,revision:8}},viewId:'installed-view'}; },
                previewBuildingBlockPolicy:async request => preview('policy-preview',request),
                setBuildingBlockPolicy:async request => { capture('policy-accept',request); return {accepted:{context:{...request.context,revision:8}}}; }
            };
            window.blockPanel = window.TaxonomyBuildingBlocks.create({root:document.getElementById('fixture'),api:window.blockApi,
                t:(key,...args) => [key,...args].join(' '), lock:() => {},
                newMetadata:rationale => ({commandId:String(window.blockCalls.length+1),rationale}),
                report:(error,node) => { node.textContent=error.message; node.hidden=false; },
                onAccepted:(result,origin) => window.blockAccepts.push({result,origin})});
            window.blockPanel.update(window.blockView,true);
        });
        const field = name => page.locator('#editorBuildingBlocks' + name);
        await field('Panel').locator('summary').first().click();
        await page.waitForFunction(() => document.getElementById('editorBuildingBlocksSourceRepository').options.length > 1);
        await run(page,field);
    } finally { await browser.close(); }
}

test('publication retains only explicitly selected elements, relations and interface nodes and requires reviewed acceptance', async () => {
    await fixture(async (page,field) => {
        await field('Publication').locator('summary').click();
        await field('BlockId').fill('records'); await field('Version').fill('1');
        await field('Title').fill('Record service'); await field('Description').fill('A bounded record service');
        await field('Elements').locator('input[value="service"]').check();
        await field('Elements').locator('input[value="record"]').check();
        await field('Relations').locator('input').check();
        await field('Interfaces').locator('input[value="service"]').check();
        await field('PublishRationale').fill('Share this reviewed subgraph');
        await field('PublishPreview').click(); await field('Review').waitFor({state:'visible'});
        assert.match(await field('Changes').textContent(),/Proposed element/);
        assert.equal(await page.evaluate(() => window.blockCalls.filter(x=>x.name.endsWith('accept')).length),0);
        const first=await page.evaluate(() => window.blockCalls.find(x=>x.name==='publication-preview').request);
        assert.deepEqual(first.definition,{blockId:'records',version:'1',title:'Record service',description:'A bounded record service',
            elementIds:['service','record'],relations:[{sourceId:'service',relationType:'ACCESS',targetId:'record'}],interfaceElementIds:['service']});
        await field('Title').fill('Changed title');
        assert.equal(await field('Review').isHidden(),true);
        await field('PublishPreview').click(); await field('Review').waitFor({state:'visible'});
        await field('Accept').click();
        await page.waitForFunction(() => window.blockAccepts.length===1);
        const calls=await page.evaluate(() => window.blockCalls.filter(x=>x.name.startsWith('publication')));
        assert.deepEqual(calls.map(x=>x.name),['publication-preview','publication-preview','publication-accept']);
        assert.deepEqual(calls[2].request,{...calls[1].request,previewFingerprint:'f'.repeat(64)});
        assert.match(await field('Receipt').textContent(),/editor.blocks.publicationSaved/);
    });
});

test('installation uses the fetched immutable source, type-compatible bindings and an explicit update of an existing instance',async()=>{
    await fixture(async(page,field)=>{
        await field('Installed').selectOption('installed');
        assert.equal(await field('InstanceId').inputValue(),'installed');
        assert.equal(await field('InstanceId').getAttribute('readonly'),'');
        assert.match(await field('CurrentVersion').textContent(),/2{40}/);
        await field('SourceRepository').selectOption('source');
        await field('SourceBranch').fill('main'); await field('SourceCommit').fill('');
        await field('LoadCatalogue').click();
        await field('Block').selectOption('0');
        const binding=field('Bindings').locator('select');
        assert.deepEqual(await binding.locator('option').evaluateAll(nodes=>nodes.map(x=>x.value)),['','service']);
        await binding.selectOption('service');
        await field('InstallRationale').fill('Upgrade the reviewed portal version');
        await field('InstallPreview').click(); await field('Review').waitFor({state:'visible'});
        assert.match(await field('ReviewIdentity').textContent(),/3{40}/);
        const request=await page.evaluate(()=>window.blockCalls.find(x=>x.name==='installation-preview').request);
        assert.deepEqual(request.source,{repositoryId:'source',branch:'main',commit:'3'.repeat(40),blockId:'portal',version:'2',digest:'b'.repeat(64)});
        assert.equal(request.instanceId,'installed'); assert.deepEqual(request.interfaceBindings,{boundary:'service'});
        assert.equal('graphDsl' in request,false);
        await field('Accept').click(); await page.waitForFunction(()=>window.blockAccepts.length===1);
        assert.equal(await page.evaluate(()=>window.blockCalls.filter(x=>x.name==='installation-accept').length),1);
    });
});

test('context changes and late responses cannot resurrect a stale acceptance and server conflicts remain visible',async()=>{
    await fixture(async(page,field)=>{
        await field('SourceRepository').selectOption('source'); await field('LoadCatalogue').click();
        await field('Block').selectOption('0'); await field('Bindings').locator('select').selectOption('service');
        await field('InstanceId').fill('new-portal'); await field('InstallRationale').fill('Reuse the selected portal');
        await page.evaluate(()=>{window.blockApi.previewBuildingBlockInstallation=request=>new Promise(resolve=>{window.finishBlockPreview=()=>resolve({fingerprint:'old',conflicts:[],preview:{change:{changes:[]}}});});});
        await field('InstallPreview').click(); await page.waitForFunction(()=>Boolean(window.finishBlockPreview));
        await page.evaluate(()=>{
            window.blockView={...window.blockView,document:{...window.blockView.document,context:{...window.blockView.document.context,revision:8}}};
            window.blockPanel.update(window.blockView,true); window.finishBlockPreview();
        });
        await page.waitForFunction(()=>!document.getElementById('editorBuildingBlocksInstallFields').disabled);
        assert.equal(await field('Review').isHidden(),true); assert.equal(await field('Accept').isDisabled(),true);
        await page.evaluate(()=>{window.blockApi.previewBuildingBlockInstallation=async()=>({fingerprint:'new',conflicts:[{code:'LOCAL_CHANGE',detail:'Local worker was edited'}],preview:{change:{changes:[]}}});});
        await field('InstallPreview').click(); await field('Review').waitFor({state:'visible'});
        assert.match(await field('Conflicts').textContent(),/Local worker was edited/);
        assert.equal(await field('Accept').isDisabled(),true);
        assert.equal(await page.evaluate(()=>window.blockCalls.filter(x=>x.name.endsWith('accept')).length),0);
    });
});

test('organization rules preserve source identity, require explicit acceptance and show unmet obligations',async()=>{
    await fixture(async(page,field)=>{
        await field('SourceRepository').selectOption('source'); await field('LoadCatalogue').click();
        await field('Block').selectOption('0');
        await field('Policies').locator('summary').click();
        assert.match(await field('PolicyInventory').textContent(),/source[\s\S]*portal/);
        assert.match(await field('Obligations').textContent(),/editor.blocks.unfulfilled/);
        await field('Organization').selectOption('city'); await field('PolicyMode').selectOption('EXCLUDE');
        await field('PolicyRationale').fill('This unit uses another approved portal');
        await field('PolicyPreview').click(); await field('Review').waitFor({state:'visible'});
        const before=await page.evaluate(()=>window.blockCalls.filter(x=>x.name.startsWith('policy')));
        assert.equal(before.length,1);
        assert.deepEqual({...before[0].request,context:undefined,metadata:undefined},
            {context:undefined,metadata:undefined,organizationId:'city',sourceRepositoryId:'source',blockId:'portal',mode:'EXCLUDE'});
        await field('Accept').click(); await page.waitForFunction(()=>window.blockAccepts.length===1);
        assert.equal(await page.evaluate(()=>window.blockCalls.filter(x=>x.name==='policy-accept').length),1);
    });
});

test('a direct policy can be removed after source access is lost without selecting an inherited rule or accepting a stale review',async()=>{
    await fixture(async(page,field)=>{
        await page.evaluate(()=>{
            window.blockApi.buildingBlockSources=async()=>[];
            window.blockApi.buildingBlockInstallations=async()=>({installations:[],obligations:[],policies:[
                {targetOrganizationId:'city',ruleOrganizationId:'city',repositoryId:'source',blockId:'portal',mode:'REQUIRE'},
                {targetOrganizationId:'city',ruleOrganizationId:'region',repositoryId:'source',blockId:'inherited',mode:'EXCLUDE'}
            ]});
            window.blockView.model.organizations.push({id:'region',title:'Region'});
            window.blockPanel.update(null,false);
            window.blockPanel.update(window.blockView,true);
        });
        await page.waitForFunction(()=>document.getElementById('editorBuildingBlocksPolicyInventory').textContent.includes('inherited'));
        assert.deepEqual(await field('SourceRepository').locator('option').evaluateAll(nodes=>nodes.map(node=>node.value)),['']);
        await field('Policies').locator('summary').click();
        await field('Organization').selectOption('city'); await field('PolicyMode').selectOption('');
        await field('PolicyRationale').fill('Remove the retired source policy and restore inheritance');
        assert.equal(await field('PolicyToRemove').count(),1,'persisted direct rules remain selectable without their source catalogue');
        const key=JSON.stringify(['city','source','portal']);
        assert.deepEqual(await field('PolicyToRemove').locator('option').evaluateAll(nodes=>nodes.map(node=>node.value)),['',key]);
        await field('PolicyToRemove').selectOption(key);
        assert.equal(await field('PolicyPreview').isDisabled(),false);
        await field('PolicyPreview').click(); await field('Review').waitFor({state:'visible'});
        const first=await page.evaluate(()=>window.blockCalls.filter(call=>call.name.startsWith('policy')));
        assert.equal(first.length,1);
        assert.deepEqual({...first[0].request,context:undefined,metadata:undefined},
            {context:undefined,metadata:undefined,organizationId:'city',sourceRepositoryId:'source',blockId:'portal',mode:null});
        assert.match(await field('ReviewIdentity').textContent(),/city.*source.*portal/);
        assert.equal(await page.evaluate(()=>window.blockCalls.filter(call=>call.name==='catalogue').length),0);
        await field('Organization').selectOption('region');
        assert.equal(await field('Review').isHidden(),true);
        assert.equal(await field('PolicyPreview').isDisabled(),true);
        assert.deepEqual(await field('PolicyToRemove').locator('option').evaluateAll(nodes=>nodes.map(node=>node.value)),['']);
        await field('Organization').selectOption('city'); await field('PolicyToRemove').selectOption(key);
        await field('PolicyPreview').click(); await field('Review').waitFor({state:'visible'});
        await page.evaluate(()=>{
            window.blockView.document.context.revision=8;
            window.blockPanel.update(window.blockView,true);
        });
        assert.equal(await field('Review').isHidden(),true);
        assert.equal(await field('Accept').isDisabled(),true);
        assert.equal(await page.evaluate(()=>window.blockCalls.filter(call=>call.name==='policy-accept').length),0);
        await field('PolicyToRemove').selectOption(key);
        await field('PolicyPreview').click(); await field('Review').waitFor({state:'visible'});
        await field('Accept').click(); await page.waitForFunction(()=>window.blockAccepts.length===1);
        const calls=await page.evaluate(()=>window.blockCalls.filter(call=>call.name.startsWith('policy')));
        assert.deepEqual(calls.at(-1),{name:'policy-accept',request:{...calls.at(-2).request,previewFingerprint:'f'.repeat(64)}});
        assert.equal(calls.at(-1).request.context.revision,8);
        assert.equal(calls.at(-1).request.organizationId,'city');
        assert.equal(calls.at(-1).request.mode,null);
    });
});

test('uncertain acceptance stays a deliberate retry of the same reviewed command without issuing an automatic second write',async()=>{
    await fixture(async(page,field)=>{
        await field('SourceRepository').selectOption('source'); await field('LoadCatalogue').click();
        await field('Block').selectOption('0'); await field('Bindings').locator('select').selectOption('service');
        await field('InstanceId').fill('new-portal'); await field('InstallRationale').fill('Reuse the portal');
        await page.evaluate(()=>{
            window.writeRequests=[];
            window.blockApi.installBuildingBlock=async request=>{
                window.writeRequests.push(request);
                if(window.writeRequests.length===1) throw Object.assign(new Error('Delivery outcome is unknown'),{status:503});
                return {accepted:{context:{...request.context,revision:8}}};
            };
        });
        await field('InstallPreview').click(); await field('Review').waitFor({state:'visible'});
        await field('Accept').click(); await field('Error').waitFor({state:'visible'});
        assert.match(await field('Error').textContent(),/outcome is unknown/);
        assert.equal(await page.evaluate(()=>window.writeRequests.length),1);
        assert.equal(await field('Accept').isDisabled(),false);
        await field('Accept').click(); await page.waitForFunction(()=>window.blockAccepts.length===1);
        assert.equal(await page.evaluate(()=>window.writeRequests[0]===window.writeRequests[1]),true);
        assert.equal(await page.evaluate(()=>window.writeRequests.length),2);
    });
});

test('narrow screens retain the complete source identity and a usable semantic review without horizontal overflow',async()=>{
    await fixture(async(page,field)=>{
        await page.setViewportSize({width:390,height:844});
        await field('SourceRepository').selectOption('source'); await field('LoadCatalogue').click();
        await field('Block').selectOption('0'); await field('Bindings').locator('select').selectOption('service');
        await field('InstanceId').fill('new-portal'); await field('InstallRationale').fill('Reuse the selected published portal');
        await field('InstallPreview').click(); await field('Review').waitFor({state:'visible'});
        const layout=await page.evaluate(()=>({width:document.documentElement.clientWidth,scroll:document.documentElement.scrollWidth,
            source:document.getElementById('editorBuildingBlocksSourceIdentity').textContent,
            buttons:Array.from(document.querySelectorAll('#editorBuildingBlocksReview button')).map(button=>({width:button.getBoundingClientRect().width,height:button.getBoundingClientRect().height}))}));
        assert.ok(layout.scroll<=layout.width+1,JSON.stringify(layout));
        assert.match(layout.source,/3{40}/);
        assert.ok(layout.buttons.every(button=>button.width>=44 && button.height>=44));
        if(process.env.TAXONOMY_UI_CAPTURE_DIR) await field('Panel').screenshot({path:resolve(process.env.TAXONOMY_UI_CAPTURE_DIR,'building-block-mobile.png')});
    });
});

test('a mutable shared context cannot rewrite the target of an already reviewed installation',async()=>{
    await fixture(async(page,field)=>{
        await field('SourceRepository').selectOption('source'); await field('LoadCatalogue').click();
        await field('Block').selectOption('0'); await field('Bindings').locator('select').selectOption('service');
        await field('InstanceId').fill('new-portal'); await field('InstallRationale').fill('Retain the reviewed target');
        await field('InstallPreview').click(); await field('Review').waitFor({state:'visible'});
        await page.evaluate(()=>{window.blockView.document.context.revision=8; window.blockPanel.update(window.blockView,true);});
        assert.equal(await field('Review').isHidden(),true);
        assert.equal(await field('Accept').isDisabled(),true);
        assert.equal(await page.evaluate(()=>window.blockCalls.find(x=>x.name==='installation-preview').request.context.revision),7);
        await field('InstallPreview').click(); await field('Review').waitFor({state:'visible'});
        await page.evaluate(()=>{window.blockView.document.context.writeMode='SHARED_WORKSPACE'; window.blockPanel.update(window.blockView,true);});
        assert.equal(await field('Review').isHidden(),true);
        assert.equal(await field('Accept').isDisabled(),true);
        assert.equal(await page.evaluate(()=>window.blockCalls.filter(x=>x.name==='installation-preview').at(-1).request.context.writeMode),'PRIVATE_WORKSPACE');
    });
});

test('catalogue preserves policy ranking and keeps excluded versions visible while obligations identify installed conflicts',async()=>{
    await fixture(async(page,field)=>{
        await page.evaluate(()=>{
            const original=window.blockApi.buildingBlockCatalogue;
            window.blockApi.buildingBlockCatalogue=async(...args)=>{
                const catalogue=await original(...args), block=catalogue.blocks[0];
                return {...catalogue,blocks:['REQUIRE','PREFER',null,'EXCLUDE'].map((mode,index)=>({...block,blockId:'block-'+index,mode}))};
            };
            window.blockApi.buildingBlockInstallations=async()=>({installations:[],policies:[],obligations:[
                {policy:{targetOrganizationId:'city',repositoryId:'source',blockId:'blocked',mode:'EXCLUDE'},fulfilled:false,instanceIds:['old-copy']},
                {policy:{targetOrganizationId:'city',repositoryId:'source',blockId:'absent',mode:'EXCLUDE'},fulfilled:true,instanceIds:[]},
                {policy:{targetOrganizationId:'city',repositoryId:'source',blockId:'changed',mode:'REQUIRE'},fulfilled:false,instanceIds:['edited-copy']}
            ]});
        });
        await field('Refresh').click();
        await page.waitForFunction(()=>document.getElementById('editorBuildingBlocksObligations').textContent.includes('old-copy'));
        await field('SourceRepository').selectOption('source'); await field('LoadCatalogue').click();
        const options=await field('Block').locator('option').allTextContents();
        assert.equal(options.length,5);
        assert.match(options[1],/block-0.*editor.blocks.catalogue.REQUIRE/);
        assert.match(options[2],/block-1.*editor.blocks.catalogue.PREFER/);
        assert.match(options[4],/block-3.*editor.blocks.catalogue.EXCLUDE/);
        await field('Block').selectOption('3');
        assert.equal(await field('Block').inputValue(),'3');
        assert.match(await field('SourceIdentity').textContent(),/editor.blocks.catalogue.EXCLUDE/);
        const obligations=await field('Obligations').textContent();
        assert.match(obligations,/editor.blocks.excludedPresent.*old-copy/);
        assert.match(obligations,/editor.blocks.excludedAbsent.*absent/);
        assert.match(obligations,/editor.blocks.requireReview.*edited-copy/);
    });
});

test('publication and instance identities expose the same identifier bounds as the domain',async()=>{
    await fixture(async(page,field)=>{
        await field('Publication').locator('summary').click();
        assert.equal(await field('BlockId').getAttribute('maxlength'),'80');
        assert.equal(await field('Version').getAttribute('maxlength'),'64');
        assert.equal(await field('InstanceId').getAttribute('maxlength'),'64');
        await field('Version').fill('release / 1');
        assert.equal(await field('Version').evaluate(input=>input.checkValidity()),false);
        await field('Version').fill('release-1.0_rc1');
        assert.equal(await field('Version').evaluate(input=>input.checkValidity()),true);
    });
});

test('catalogue interfaces offer only matching type and case-insensitive UUID while preserving ordinary type-only choices',async()=>{
    await fixture(async(page,field)=>{
        await page.evaluate(()=>{
            const uuid='a744e414-e169-45dc-87f2-e291d5bf67de';
            window.blockView.model.elements[0].extensions={'x-catalogue-uuid':uuid};
            window.blockView.model.elements.push(
                {id:'wrong-identity',type:'ApplicationService',title:'Other catalogue service',extensions:{'x-catalogue-uuid':'b744e414-e169-45dc-87f2-e291d5bf67de'}},
                {id:'ordinary',type:'ApplicationService',title:'Unbound local service',extensions:{}},
                {id:'wrong-type',type:'Capability',title:'Different type',extensions:{'x-catalogue-uuid':uuid}});
            const original=window.blockApi.buildingBlockCatalogue;
            window.blockApi.buildingBlockCatalogue=async(...args)=>{
                const catalogue=await original(...args);
                catalogue.blocks[0].elements[0].catalogueUuid=uuid.toUpperCase();
                return catalogue;
            };
        });
        await field('SourceRepository').selectOption('source'); await field('LoadCatalogue').click();
        await field('Block').selectOption('0');
        const binding=field('Bindings').locator('select');
        assert.deepEqual(await binding.locator('option').evaluateAll(nodes=>nodes.map(node=>node.value)),['','service']);
        await page.evaluate(()=>{
            delete window.blockView.model.elements[0].extensions['x-catalogue-uuid'];
            window.blockView.document.context.revision++;window.blockPanel.update(window.blockView,true);
        });
        assert.deepEqual(await binding.locator('option').evaluateAll(nodes=>nodes.map(node=>node.value)),['']);
        assert.match(await field('Bindings').textContent(),/editor.blocks.noCatalogueInterface.*A744E414-E169-45DC-87F2-E291D5BF67DE/);
        await page.evaluate(()=>{
            const original=window.blockApi.buildingBlockCatalogue;
            window.blockApi.buildingBlockCatalogue=async(...args)=>{
                const catalogue=await original(...args); delete catalogue.blocks[0].elements[0].catalogueUuid; return catalogue;
            };
        });
        await field('LoadCatalogue').click(); await field('Block').selectOption('0');
        assert.deepEqual(await binding.locator('option').evaluateAll(nodes=>nodes.map(node=>node.value)),['','service','wrong-identity','ordinary']);
    });
});
